package com.github.maoyingshi.osc.tv.utils;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.api.config.LiveConfig;
import com.github.maoyingshi.osc.tv.api.config.VodConfig;
import com.github.maoyingshi.osc.tv.api.config.WallConfig;
import com.github.maoyingshi.osc.tv.bean.Backup;
import com.github.maoyingshi.osc.tv.event.ConfigEvent;
import com.github.maoyingshi.osc.tv.event.RefreshEvent;
import com.github.maoyingshi.osc.tv.impl.Callback;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.utils.Path;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public final class AppBackup {

    public static final String PREFIX = "bak-";
    public static final String SUFFIX = ".zip";

    private static final String LEGACY_PREFIX = "webhtv-backup-";

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.ROOT);
    private static final String DATA = "backup.json";
    private static final String MANIFEST = "manifest.json";
    private static final String SHARED = "shared-files.zip";
    private static final String LOGIN = "login-state.zip";
    private static final String APP_FILES = "app-files/";
    // 符号链接单独存：条目名 app-links/<相对路径>，内容是链接目标原文。
    // lab rootfs 里 /bin -> usr/bin 这类链接按普通文件/目录跟随复制会重复、
    // 成环甚至把系统文件抄进备份，恢复出来也不是链接，rootfs 直接不可用。
    private static final String APP_LINKS = "app-links/";
    private static final int BUFFER_SIZE = 128 * 1024;

    private AppBackup() {
    }

    public static String fileName() {
        return fileName(false);
    }

    public static String fileName(boolean partial) {
        return PREFIX + LocalDateTime.now().format(STAMP) + (partial ? "-partial" : "") + SUFFIX;
    }

    public static boolean isBackup(File file) {
        if (file == null || !file.isFile()) return false;
        String name = file.getName();
        return isBackupZipName(name) || (name.endsWith(".bk.gz") && (name.startsWith("tv-") || name.startsWith("WebHomeTV-")));
    }

    public static boolean isBackupZipName(String name) {
        return hasBackupPrefix(name) && name.endsWith(SUFFIX);
    }

    public static boolean isPartialBackupName(String name) {
        return isBackupZipName(name) && name.endsWith("-partial" + SUFFIX);
    }

    public static boolean isBackupManifestName(String name) {
        return hasBackupPrefix(name) && name.endsWith(".json");
    }

    public static String backupSortKey(String name) {
        if (!isBackupZipName(name)) return "";
        int prefixLength = name.startsWith(PREFIX) ? PREFIX.length() : LEGACY_PREFIX.length();
        String key = name.substring(prefixLength, name.length() - SUFFIX.length());
        return key.endsWith("-partial") ? key.substring(0, key.length() - "-partial".length()) : key;
    }

    public static int compareBackupNames(String left, String right) {
        int timestamp = backupSortKey(left).compareToIgnoreCase(backupSortKey(right));
        if (timestamp != 0) return timestamp;
        return Boolean.compare(isPartialBackupName(right), isPartialBackupName(left));
    }

    private static boolean hasBackupPrefix(String name) {
        return name != null && (name.startsWith(PREFIX) || name.startsWith(LEGACY_PREFIX));
    }

    public static File createTemp() throws IOException {
        return createTempResult(null).getFile();
    }

    public static File createTemp(Progress progress) throws IOException {
        return createTempResult(progress).getFile();
    }

    public static CreatedBackup createTempResult(Progress progress) throws IOException {
        File file = File.createTempFile(PREFIX, SUFFIX, Path.cache());
        try {
            return new CreatedBackup(file, create(file, progress));
        } catch (IOException e) {
            Path.clear(file);
            throw e;
        }
    }

    public static CreateResult create(File target) throws IOException {
        return create(target, null);
    }

    public static CreateResult create(File target, Progress progress) throws IOException {
        return create(target, progress, false);
    }

    /**
     * @param automatic 退出时自动备份：排除整个 lab 树（含 rootfs，动辄数百 MB，
     *                  每次退出整包复制既拖慢退出又让保留的 7 份迅速吃满存储），
     *                  清单登记 excludedAppFamilies，恢复时不触碰现有 lab；
     *                  手动完整备份（automatic=false）保留 lab 全部数据。
     */
    public static synchronized CreateResult create(File target, Progress progress, boolean automatic) throws IOException {
        SyncFiles.Archive shared = null;
        LoginStateSync.Archive login = null;
        File staging = null;
        try {
            if (target == null) throw new IOException("备份路径无效");
            if (target.isDirectory()) throw new IOException("备份路径是目录: " + target.getAbsolutePath());
            notifyProgress(progress, "整理数据库和设置", 5, 0, 0);
            Backup backup = Backup.create();
            if (backup.getConfig().isEmpty()) throw new IOException("没有可备份的接口配置");
            notifyProgress(progress, "整理共享数据文件", 15, 0, 0);
            StringBuilder warning = new StringBuilder();
            int customCspSourceFiles = 0;
            int customCspFiles = 0;
            try {
                customCspSourceFiles = SyncFiles.countFiles(SyncFiles.CUSTOM_CSP_PATH);
                shared = SyncFiles.createArchive(SyncFiles.getPaths(SyncFiles.DEFAULT_PATHS));
                customCspFiles = SyncFiles.countArchiveFiles(shared == null ? null : shared.getFile(), SyncFiles.CUSTOM_CSP_PATH);
                if (customCspFiles < customCspSourceFiles) appendWarning(warning, "站点注入文件未完整写入备份");
            } catch (Throwable e) {
                if (shared != null) shared.delete();
                shared = null;
                appendWarning(warning, "共享数据文件未写入备份");
                SpiderDebug.log("backup", "shared archive warning error=%s", e.getMessage());
                SpiderDebug.log("backup", e);
            }
            notifyProgress(progress, "整理登录态和云盘凭据", 30, shared == null ? 0 : shared.getZipSize(), 0);
            try {
                login = LoginStateSync.createArchive();
            } catch (Throwable e) {
                login = null;
                appendWarning(warning, "登录态和云盘凭据未写入备份");
                SpiderDebug.log("backup", "login archive warning error=%s", e.getMessage());
            }
            String warningText = warning.toString();
            byte[] data = backup.toString().getBytes(StandardCharsets.UTF_8);
            Set<String> completeFamilies = existingAppFamilies(Path.files(), automatic);
            long total = data.length + 4096 + appFilesSize(Path.files(), Path.files(), automatic);
            if (shared != null) total += shared.getFile().length();
            if (login != null) total += login.getFile().length();
            Counter counter = new Counter(total, progress);
            staging = createStagingFile(target);
            try (ZipOutputStream output = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(staging), BUFFER_SIZE))) {
                addBytes(output, DATA, data, counter);
                if (shared != null) addFile(output, SHARED, shared.getFile(), counter);
                if (login != null) addFile(output, LOGIN, login.getFile(), counter);
                addAppFiles(output, Path.files(), Path.files(), counter, automatic, completeFamilies);
                // 清单最后写：要登记实际写入的 app 文件计数与校验和，
                // 恢复时先完整校验再替换，损坏备份不伤现有数据。
                byte[] manifest = manifest(shared, login, customCspSourceFiles, customCspFiles,
                        backup.getWebHomeExtensionPreferenceCount(), backup.getWebHomeExtensionSourceCount(),
                        warningText, automatic, completeFamilies, counter, data).getBytes(StandardCharsets.UTF_8);
                addBytes(output, MANIFEST, manifest, counter);
            }
            publishFile(staging, target);
            staging = null;
            notifyProgress(progress, warningText.isEmpty() ? "备份完成" : "备份完成，但部分数据未写入", 100, target.length(), target.length());
            SpiderDebug.log("backup", "create complete file=%s size=%d warning=%s", target.getAbsolutePath(), target.length(), warningText);
            return new CreateResult(warningText);
        } catch (Throwable e) {
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException(e);
        } finally {
            Path.clear(staging);
            if (shared != null) shared.delete();
            if (login != null) login.delete();
        }
    }

    public static boolean delete(File item) {
        if (item == null) return false;
        if (!item.exists()) return true;
        if (!item.isFile()) return false;
        return item.delete() || !item.exists();
    }

    private static File createStagingFile(File target) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory()) {
            throw new IOException("无法创建备份目录: " + parent.getAbsolutePath());
        }
        return new File(parent, "." + target.getName() + ".tmp." + System.nanoTime());
    }

    public static void publishFile(File staging, File target) throws IOException {
        if (target.isDirectory()) throw new IOException("备份路径是目录: " + target.getAbsolutePath());
        if (!staging.isFile()) throw new IOException("备份临时文件不存在: " + staging.getAbsolutePath());
        if (staging.renameTo(target)) return;
        if (target.exists()) {
            File rollback = new File(target.getParentFile(), "." + target.getName() + ".bak." + System.nanoTime());
            if (target.renameTo(rollback)) {
                if (staging.renameTo(target)) {
                    rollback.delete();
                    return;
                }
                if (!rollback.renameTo(target)) {
                    throw new IOException("无法恢复原备份，已保留至: " + rollback.getAbsolutePath());
                }
            }
        }
        throw new IOException("无法写入备份文件: " + target.getAbsolutePath());
    }

    public static RestoreResult restore(File source) throws IOException {
        return restore(source, null);
    }

    /**
     * 恢复先完整校验、后替换：整包先解到 cache 暂存目录并逐条读完
     * （zip CRC、清单校验和、backup.json 可解析、共享/登录内层 zip 可读），
     * 任一校验失败直接抛错，现有插件/主题/字体/lab 与数据库原样不动。
     * 校验通过后 app 文件按族整体替换（备份包含该族才替换该族，旧文件
     * 清掉；备份未包含/自动备份排除的族不触碰），替换前旧族移到
     * files 内回滚目录，任一步失败回滚旧族并保留原状。
     */
    public static synchronized RestoreResult restore(File source, Progress progress) throws IOException {
        long sourceSize = source == null ? 0 : source.length();
        notifyProgress(progress, "读取备份文件", 5, sourceSize, sourceSize);
        if (!isZip(source)) return restoreLegacy(source, progress);
        File stage = Files.createTempDirectory(Path.cache().toPath(), "restore-stage-").toFile();
        try {
            StagedBackup staged = stageBackup(source, stage);
            notifyProgress(progress, "校验备份内容", 45, sourceSize, sourceSize);
            Backup backup = Backup.objectFrom(staged.json);
            if (backup.getConfig().isEmpty()) throw new IOException("备份缺少接口配置数据");
            ManifestInfo info = parseManifest(staged, backup);
            validateInnerArchive(staged.shared, info.sharedFiles, true, "共享数据文件");
            validateInnerArchive(staged.login, info.loginFiles, false, "登录态和云盘凭据");
            // 清单登记的完整族（含空族）与条目实际包含的族取并集：
            // 备份包含该族才整族替换，未包含/被排除的族不触碰。
            Set<String> replaceFamilies = new LinkedHashSet<>(
                    inferCompleteFamilies(staged.fileRels, staged.links.keySet()));
            if (info.completeFamilies != null) replaceFamilies.addAll(info.completeFamilies);
            replaceFamilies.removeAll(info.excludedFamilies);
            StringBuilder restoreWarning = new StringBuilder(info.warning);
            int skipped = staged.skippedEntries;
            for (String relative : staged.fileRels) if (info.excludedFamilies.contains(appFamilyOf(relative))) skipped++;
            for (String relative : staged.links.keySet()) if (info.excludedFamilies.contains(appFamilyOf(relative))) skipped++;
            if (skipped > 0) appendWarning(restoreWarning, "备份中 " + skipped + " 个不受支持或被排除的文件条目已跳过");
            if (info.automatic) appendWarning(restoreWarning, "自动备份未包含实验室（lab）数据，现有实验室数据已保留");

            File filesRoot = Path.files().getCanonicalFile();
            File rollback = Files.createTempDirectory(filesRoot.toPath(), ".restore-rollback-").toFile();
            RestoreJournal journal = new RestoreJournal();
            Backup snapshot = null;
            boolean databaseStarted = false;
            int sharedFiles = 0;
            int loginFiles = 0;
            int appFiles = 0;
            try {
                notifyProgress(progress, "恢复应用文件", 55, sourceSize, sourceSize);
                appFiles = applyStagedAppFiles(staged, filesRoot, rollback, journal,
                        replaceFamilies, info.excludedFamilies);
                notifyProgress(progress, "恢复共享数据文件", 65, sourceSize, sourceSize);
                sharedFiles = staged.shared == null ? 0 : SyncFiles.restoreArchive(staged.shared);
                notifyProgress(progress, "恢复登录态和云盘凭据", 75, sourceSize, sourceSize);
                loginFiles = staged.login == null ? 0 : LoginStateSync.restoreArchive(staged.login);
                notifyProgress(progress, "恢复数据库和设置", 85, sourceSize, sourceSize);
                try {
                    snapshot = Backup.create();
                } catch (Throwable ignored) {
                    snapshot = null;
                }
                databaseStarted = true;
                backup.restore(true);
            } catch (Throwable e) {
                rollbackAppFiles(filesRoot, rollback, journal, replaceFamilies);
                if (databaseStarted && snapshot != null) {
                    try {
                        snapshot.restore(true);
                    } catch (Throwable rollbackError) {
                        SpiderDebug.log("backup", "database rollback failed error=%s", rollbackError.getMessage());
                    }
                }
                if (e instanceof IOException) throw (IOException) e;
                throw new IOException(e);
            } finally {
                deleteTreeQuietly(rollback);
            }
            reload();
            if (restoreWarning.length() > 0) restoreWarning.append("，其余可用数据已恢复");
            String warningText = restoreWarning.toString();
            notifyProgress(progress, warningText.isEmpty() ? "恢复完成" : "恢复完成，但部分数据缺失", 100, sourceSize, sourceSize);
            SpiderDebug.log("backup", "restore complete shared=%d login=%d app=%d warning=%s", sharedFiles, loginFiles, appFiles, warningText);
            return new RestoreResult(sharedFiles, loginFiles, appFiles, false, warningText);
        } finally {
            deleteTreeQuietly(stage);
        }
    }

    /** 解包到暂存目录并逐条读完校验 CRC；不触碰任何现有数据。 */
    private static StagedBackup stageBackup(File source, File stage) throws IOException {
        StagedBackup staged = new StagedBackup();
        staged.appDir = new File(stage, "app-files");
        if (!staged.appDir.mkdirs()) throw new IOException("无法创建恢复暂存目录");
        File filesRoot = Path.files().getCanonicalFile();
        Set<String> seen = new HashSet<>();
        byte[] buffer = new byte[BUFFER_SIZE];
        try (ZipInputStream input = new ZipInputStream(new BufferedInputStream(new FileInputStream(source), BUFFER_SIZE))) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                String rawName = entry.getName();
                String name = safe(rawName);
                if (name.isEmpty()) {
                    drain(input, buffer);
                    if (rawName != null && !rawName.isEmpty() && !entry.isDirectory())
                        throw new IOException("备份条目路径不合法: " + rawName);
                    input.closeEntry();
                    continue;
                }
                if (entry.isDirectory()) {
                    drain(input, buffer);
                    input.closeEntry();
                    continue;
                }
                if (!seen.add(name)) throw new IOException("备份条目重复: " + name);
                if (DATA.equals(name)) {
                    staged.json = new String(readEntry(input, buffer), StandardCharsets.UTF_8);
                } else if (MANIFEST.equals(name)) {
                    staged.manifestJson = new String(readEntry(input, buffer), StandardCharsets.UTF_8);
                } else if (SHARED.equals(name)) {
                    staged.shared = extractTemp(input, stage, "shared.zip", buffer);
                } else if (LOGIN.equals(name)) {
                    staged.login = extractTemp(input, stage, "login.zip", buffer);
                } else if (name.startsWith(APP_FILES)) {
                    String relative = safe(name.substring(APP_FILES.length()));
                    if (!validRelative(relative)) throw new IOException("备份条目路径不合法: " + name);
                    staged.appFileCount++;
                    if (skipAppFileRelative(relative, false)) {
                        drainDigest(input, buffer, staged.appDigest, name);
                        staged.skippedEntries++;
                    } else {
                        File target = new File(staged.appDir, relative);
                        copyEntryDigest(input, target, buffer, staged.appDigest, name);
                        staged.fileRels.add(relative);
                    }
                } else if (name.startsWith(APP_LINKS)) {
                    String relative = safe(name.substring(APP_LINKS.length()));
                    if (!validRelative(relative)) throw new IOException("备份条目路径不合法: " + name);
                    byte[] targetBytes = readEntry(input, buffer);
                    String linkTarget = new String(targetBytes, StandardCharsets.UTF_8);
                    staged.appLinkCount++;
                    digestAppEntry(staged.appDigest, name, targetBytes);
                    if (skipAppFileRelative(relative, true)
                            || effectiveLinkTarget(relative, linkTarget, filesRoot) == null) {
                        staged.skippedEntries++;
                    } else {
                        staged.links.put(relative, linkTarget);
                    }
                } else {
                    // 未知条目（新版备份的附加数据）：读完校验 CRC 后跳过。
                    drain(input, buffer);
                    staged.skippedEntries++;
                }
                input.closeEntry();
            }
        }
        if (staged.json.isEmpty()) throw new IOException("备份缺少接口配置数据");
        return staged;
    }

    private static boolean validRelative(String relative) {
        if (relative == null || relative.isEmpty()) return false;
        for (String part : relative.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) return false;
        }
        return true;
    }

    private static void drainDigest(ZipInputStream input, byte[] buffer,
                                    MessageDigest digest, String entryName) throws IOException {
        digest.update(entryName.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) 0);
        int read;
        while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        digest.update((byte) 0);
    }

    private static void drain(ZipInputStream input, byte[] buffer) throws IOException {
        while (input.read(buffer) != -1) {
            // 读完条目以校验 CRC，内容丢弃。
        }
    }

    /** 内层 zip（共享/登录）恢复前完整读一遍：损坏在此抛错，不写一半。 */
    private static void validateInnerArchive(File archive, int expectedFiles, boolean exactCount, String label) throws IOException {
        if (archive == null) {
            if (expectedFiles > 0) throw new IOException("备份缺少" + label + "，已取消恢复");
            return;
        }
        int files = 0;
        byte[] buffer = new byte[BUFFER_SIZE];
        try (ZipInputStream input = new ZipInputStream(new BufferedInputStream(new FileInputStream(archive), BUFFER_SIZE))) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                drain(input, buffer);
                if (!entry.isDirectory()) files++;
                input.closeEntry();
            }
        } catch (IOException e) {
            throw new IOException("备份中的" + label + "已损坏，已取消恢复", e);
        }
        if (expectedFiles > 0 && (exactCount ? files != expectedFiles : files == 0))
            throw new IOException("备份中的" + label + "不完整，已取消恢复");
    }

    private static ManifestInfo parseManifest(StagedBackup staged, Backup backup) throws IOException {
        ManifestInfo info = new ManifestInfo();
        if (staged.manifestJson == null || staged.manifestJson.isEmpty()) return info;
        JsonObject object;
        try {
            object = App.gson().fromJson(staged.manifestJson, JsonObject.class);
        } catch (Throwable e) {
            throw new IOException("备份清单损坏，已取消恢复", e);
        }
        if (object == null) throw new IOException("备份清单损坏，已取消恢复");
        info.sharedFiles = integer(object, "sharedFiles");
        info.loginFiles = integer(object, "loginStateFiles");
        info.warning = validateManifest(object, staged.shared, backup);
        if (integer(object, "version") < 4) return info;
        JsonElement automatic = object.get("automatic");
        info.automatic = automatic != null && automatic.isJsonPrimitive()
                && automatic.getAsJsonPrimitive().isBoolean() && automatic.getAsBoolean();
        info.completeFamilies = familyArray(object, "completeAppFamilies");
        info.excludedFamilies = familyArray(object, "excludedAppFamilies");
        if (!sha256Hex(staged.json.getBytes(StandardCharsets.UTF_8)).equals(string(object, "dataSha256")))
            throw new IOException("备份数据校验和不匹配，已取消恢复");
        verifyArchiveChecksum(staged.shared, string(object, "sharedSha256"), "共享数据文件");
        verifyArchiveChecksum(staged.login, string(object, "loginSha256"), "登录态和云盘凭据");
        if (!hex(staged.appDigest.digest()).equals(string(object, "appSha256"))
                || integer(object, "appFiles") != staged.appFileCount
                || integer(object, "appLinks") != staged.appLinkCount)
            throw new IOException("备份应用文件校验和不匹配，已取消恢复");
        return info;
    }

    private static void verifyArchiveChecksum(File archive, String expected, String label) throws IOException {
        if (expected == null || expected.isEmpty()) {
            if (archive != null) throw new IOException("备份清单与" + label + "不一致，已取消恢复");
            return;
        }
        if (archive == null || !sha256Hex(archive).equals(expected))
            throw new IOException("备份中的" + label + "校验和不匹配，已取消恢复");
    }

    private static Set<String> familyArray(JsonObject object, String key) throws IOException {
        Set<String> result = new LinkedHashSet<>();
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) return result;
        if (!element.isJsonArray()) throw new IOException("备份清单损坏，已取消恢复");
        for (JsonElement item : element.getAsJsonArray()) {
            if (!item.isJsonPrimitive()) throw new IOException("备份清单损坏，已取消恢复");
            String family = item.getAsString();
            if (!isKnownAppFamily(family)) throw new IOException("备份清单包含未知数据族: " + family);
            result.add(family);
        }
        return result;
    }

    static boolean isKnownAppFamily(String family) {
        if (family == null || family.isEmpty() || family.contains("/")) return false;
        if (family.startsWith("wallpaper_")) return !"wallpaper_cache".equals(family);
        return Set.of("home_themes", "theme_fonts", "plugins", "fonts", "localSource",
                "cat_source_imports", "lab_local_config.json", "lab", "mpv").contains(family);
    }

    static String appFamilyOf(String relative) {
        int slash = relative.indexOf('/');
        return slash < 0 ? relative : relative.substring(0, slash);
    }

    /**
     * 旧备份（清单无完整族登记）按条目推断完整族：出现该族文件即整族替换；
     * lab 只有 bin 下链接时不算完整族（包数据未必在备份里），只叠加链接，
     * 不能把现有实验室包清掉。
     */
    static Set<String> inferCompleteFamilies(Set<String> fileRels, Set<String> linkRels) {
        Set<String> result = new LinkedHashSet<>();
        for (String relative : fileRels) {
            String family = appFamilyOf(relative);
            if (isKnownAppFamily(family)) result.add(family);
        }
        for (String relative : linkRels) {
            String family = appFamilyOf(relative);
            if (!isKnownAppFamily(family)) continue;
            if ("lab".equals(family) && relative.startsWith("lab/bin/")) continue;
            result.add(family);
        }
        return result;
    }

    /** 备份时现存的数据族（空目录也登记，恢复时整族清成空）；自动备份排除 lab。 */
    private static Set<String> existingAppFamilies(File filesRoot, boolean automatic) {
        Set<String> result = new LinkedHashSet<>();
        File[] children = filesRoot == null ? null : filesRoot.listFiles();
        if (children == null) return result;
        for (File child : children) {
            String name = child.getName();
            if (!isKnownAppFamily(name)) continue;
            if (automatic && "lab".equals(name)) continue;
            result.add(name);
        }
        return result;
    }

    private static int applyStagedAppFiles(StagedBackup staged, File filesRoot, File rollback,
                                           RestoreJournal journal, Set<String> replaceFamilies,
                                           Set<String> excludedFamilies) throws IOException {
        int count = 0;
        for (String family : replaceFamilies) {
            File current = new File(filesRoot, family);
            File stagedFamily = new File(staged.appDir, family);
            File rollbackFamily = new File(rollback, family);
            List<String> preserved = preservedPaths(family, current);
            if (existsOrLink(current)) moveTree(current, rollbackFamily);
            if (existsOrLink(stagedFamily)) moveTree(stagedFamily, current);
            else if (isDirectoryFamily(family) && !staged.links.containsKey(family)
                    && !current.mkdirs() && !current.isDirectory())
                throw new IOException("无法重建数据目录: " + family);
            for (String relative : preserved) {
                File source = new File(rollbackFamily, relative);
                File target = new File(current, relative);
                if (existsOrLink(source) && !existsOrLink(target)) copyTree(source, target);
            }
            if ("lab".equals(family)) setExecutableTree(current);
            for (String relative : staged.fileRels) if (family.equals(appFamilyOf(relative))) count++;
        }
        for (String relative : staged.fileRels) {
            String family = appFamilyOf(relative);
            if (replaceFamilies.contains(family) || excludedFamilies.contains(family)) continue;
            File target = new File(filesRoot, relative);
            snapshotOverlay(filesRoot, target, relative, rollback, journal);
            copyTree(new File(staged.appDir, relative), target);
            if (relative.startsWith("lab/")) target.setExecutable(true, false);
            count++;
        }
        for (Map.Entry<String, String> link : staged.links.entrySet()) {
            String relative = link.getKey();
            String family = appFamilyOf(relative);
            if (excludedFamilies.contains(family)) continue;
            if (!replaceFamilies.contains(family))
                snapshotOverlay(filesRoot, new File(filesRoot, relative), relative, rollback, journal);
            if (!restoreLink(relative, link.getValue()))
                throw new IOException("恢复符号链接失败: " + relative);
            count++;
        }
        return count;
    }

    private static boolean isDirectoryFamily(String family) {
        return !"lab_local_config.json".equals(family) && !family.startsWith("wallpaper_");
    }

    /**
     * 整族替换时保留的运行时文件：lab/bin 下的 7zz/proot 等普通文件与
     * mpv/subfont.ttf 本就不进备份（可再生/再下载），替换时带回，避免
     * 恢复后实验室/字幕字体要重新准备；其余旧文件一律清掉。
     */
    private static List<String> preservedPaths(String family, File current) {
        List<String> result = new ArrayList<>();
        if ("mpv".equals(family)) {
            if (new File(current, "subfont.ttf").isFile()
                    && !Files.isSymbolicLink(new File(current, "subfont.ttf").toPath()))
                result.add("subfont.ttf");
            return result;
        }
        if (!"lab".equals(family)) return result;
        File bin = new File(current, "bin");
        collectRegularFiles(current, bin, result);
        return result;
    }

    private static void collectRegularFiles(File root, File file, List<String> result) {
        if (file == null || Files.isSymbolicLink(file.toPath()) || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) collectRegularFiles(root, child, result);
            return;
        }
        if (file.isFile())
            result.add(root.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/'));
    }

    private static void setExecutableTree(File file) {
        if (file == null || Files.isSymbolicLink(file.toPath()) || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) setExecutableTree(child);
            return;
        }
        // zip 不存权限位：lab 包里的可执行文件恢复后没 +x 就跑不起来。
        if (file.isFile()) file.setExecutable(true, false);
    }

    private static void snapshotOverlay(File filesRoot, File target, String relative, File rollback,
                                        RestoreJournal journal) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs())
            throw new IOException("无法创建目录: " + parent);
        if (parent == null || !inside(filesRoot, parent.getCanonicalFile()))
            throw new IOException("恢复目标越界: " + relative);
        if (Files.isSymbolicLink(target.toPath())) {
            journal.overlayLinks.put(relative, Files.readSymbolicLink(target.toPath()).toString());
            Files.delete(target.toPath());
        } else if (target.isFile()) {
            moveTree(target, new File(new File(rollback, "overlay"), relative));
        } else if (target.exists()) {
            throw new IOException("恢复目标不是普通文件: " + relative);
        } else {
            journal.overlayAbsent.add(relative);
        }
    }

    private static void rollbackAppFiles(File filesRoot, File rollback, RestoreJournal journal,
                                         Set<String> replaceFamilies) {
        for (String family : replaceFamilies) {
            try {
                File current = new File(filesRoot, family);
                File rollbackFamily = new File(rollback, family);
                deleteTree(current);
                if (existsOrLink(rollbackFamily)) moveTree(rollbackFamily, current);
            } catch (Throwable e) {
                SpiderDebug.log("backup", "family rollback failed family=%s error=%s", family, e.getMessage());
            }
        }
        File overlay = new File(rollback, "overlay");
        List<String> overlayRels = new ArrayList<>();
        collectRegularFiles(overlay, overlay, overlayRels);
        for (String relative : overlayRels) {
            try {
                File target = new File(filesRoot, relative);
                deleteTree(target);
                moveTree(new File(overlay, relative), target);
            } catch (Throwable e) {
                SpiderDebug.log("backup", "overlay rollback failed file=%s error=%s", relative, e.getMessage());
            }
        }
        for (Map.Entry<String, String> link : journal.overlayLinks.entrySet()) {
            try {
                File target = new File(filesRoot, link.getKey());
                deleteTree(target);
                File parent = target.getParentFile();
                if (parent != null) parent.mkdirs();
                Files.createSymbolicLink(target.toPath(), java.nio.file.Paths.get(link.getValue()));
            } catch (Throwable e) {
                SpiderDebug.log("backup", "link rollback failed file=%s error=%s", link.getKey(), e.getMessage());
            }
        }
        for (String relative : journal.overlayAbsent) {
            try {
                deleteTree(new File(filesRoot, relative));
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean existsOrLink(File file) {
        return file != null && (file.exists() || Files.isSymbolicLink(file.toPath()));
    }

    private static void moveTree(File source, File target) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs())
            throw new IOException("无法创建目录: " + parent);
        try {
            Files.move(source.toPath(), target.toPath());
            return;
        } catch (IOException ignored) {
            // 跨文件系统或目标残留时退回复制+删除（符号链接按链接复制，不跟随）。
        }
        copyTree(source, target);
        deleteTree(source);
    }

    private static void copyTree(File source, File target) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs())
            throw new IOException("无法创建目录: " + parent);
        if (Files.isSymbolicLink(source.toPath())) {
            if (existsOrLink(target)) deleteTree(target);
            Files.createSymbolicLink(target.toPath(), Files.readSymbolicLink(source.toPath()));
            return;
        }
        if (source.isDirectory()) {
            if (!target.exists() && !target.mkdirs()) throw new IOException("无法创建目录: " + target);
            File[] children = source.listFiles();
            if (children != null) for (File child : children) copyTree(child, new File(target, child.getName()));
            return;
        }
        if (!source.isFile()) throw new IOException("恢复源不是普通文件: " + source);
        if (existsOrLink(target)) deleteTree(target);
        Files.copy(source.toPath(), target.toPath());
        if (source.canExecute()) target.setExecutable(true, false);
    }

    /** 删除文件树但绝不跟随符号链接（lab rootfs 链接指向外部时不能顺手删目标）。 */
    private static void deleteTree(File file) throws IOException {
        if (!existsOrLink(file)) return;
        if (Files.isSymbolicLink(file.toPath()) || file.isFile()) {
            Files.delete(file.toPath());
            return;
        }
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        Files.delete(file.toPath());
    }

    private static void deleteTreeQuietly(File file) {
        try {
            deleteTree(file);
        } catch (Throwable ignored) {
        }
    }

    private static final class StagedBackup {
        String json = "";
        String manifestJson = "";
        File shared;
        File login;
        File appDir;
        final Set<String> fileRels = new LinkedHashSet<>();
        final Map<String, String> links = new LinkedHashMap<>();
        final MessageDigest appDigest = newDigest();
        int appFileCount;
        int appLinkCount;
        int skippedEntries;
    }

    private static final class ManifestInfo {
        String warning = "";
        boolean automatic;
        int sharedFiles;
        int loginFiles;
        Set<String> completeFamilies;
        Set<String> excludedFamilies = Collections.emptySet();
    }

    private static final class RestoreJournal {
        final Set<String> overlayAbsent = new HashSet<>();
        final Map<String, String> overlayLinks = new LinkedHashMap<>();
    }

    private static RestoreResult restoreLegacy(File source, Progress progress) throws IOException {
        File restore = Path.cache("restore-legacy");
        try {
            FileUtil.gzipDecompress(source, restore);
            Backup backup = Backup.objectFrom(Path.read(restore));
            if (backup.getConfig().isEmpty()) throw new IOException("旧备份文件无有效配置数据");
            notifyProgress(progress, "恢复旧版数据库和设置", 75, source.length(), source.length());
            backup.restore();
            reload();
            notifyProgress(progress, "恢复完成", 100, source.length(), source.length());
            return new RestoreResult(0, 0, 0, true, "");
        } finally {
            Path.clear(restore);
        }
    }

    private static void reload() {
        VodConfig.get().clear("app-backup").init().load(new Callback());
        LiveConfig.get().clear().init().load();
        WallConfig.get().initPreservingSelection().load();
        ConfigEvent.common();
        RefreshEvent.keep();
        RefreshEvent.history();
        RefreshEvent.home();
        Backup.refreshWebHomeExtensions();
    }

    private static String manifest(SyncFiles.Archive shared, LoginStateSync.Archive login, int customCspSourceFiles, int customCspFiles, int webHomeExtensionPrefs, int webHomeExtensionSources, String warning, boolean automatic, Set<String> completeFamilies, Counter counter, byte[] data) throws IOException {
        JsonObject object = new JsonObject();
        object.addProperty("app", "WebHTV");
        // v4：登记自动/完整族/排除族与各部分 SHA-256，恢复先校验后替换；
        // 旧版应用读 v4 备份会忽略未知字段，条目顺序变化也不影响旧恢复。
        object.addProperty("version", 4);
        object.addProperty("automatic", automatic);
        object.add("completeAppFamilies", familyJson(completeFamilies));
        object.add("excludedAppFamilies", familyJson(automatic ? Set.of("lab") : Set.of()));
        object.addProperty("appFiles", counter.appFileCount);
        object.addProperty("appLinks", counter.appLinkCount);
        object.addProperty("dataSha256", sha256Hex(data));
        object.addProperty("sharedSha256", shared == null ? "" : sha256Hex(shared.getFile()));
        object.addProperty("loginSha256", login == null ? "" : sha256Hex(login.getFile()));
        object.addProperty("appSha256", hex(counter.appDigest.digest()));
        object.addProperty("createdAt", System.currentTimeMillis());
        object.addProperty("sharedFiles", shared == null ? 0 : shared.getCount());
        object.addProperty("loginStateFiles", login == null ? 0 : login.getCount());
        object.addProperty("customCspSourceFiles", customCspSourceFiles);
        object.addProperty("customCspFiles", customCspFiles);
        object.addProperty("webHomeExtensionPrefs", webHomeExtensionPrefs);
        object.addProperty("webHomeExtensionSources", webHomeExtensionSources);
        object.addProperty("warning", warning == null ? "" : warning);
        return App.gson().toJson(object);
    }

    private static JsonArray familyJson(Set<String> families) {
        JsonArray array = new JsonArray();
        List<String> sorted = new ArrayList<>(families);
        Collections.sort(sorted);
        for (String family : sorted) array.add(family);
        return array;
    }

    private static String validateManifest(JsonObject object, File shared, Backup backup) {
        if (integer(object, "version") < 3) return "";
        StringBuilder warning = new StringBuilder(string(object, "warning"));
        int expectedCustomCsp = Math.max(integer(object, "customCspSourceFiles"), integer(object, "customCspFiles"));
        try {
            int actualCustomCsp = SyncFiles.countArchiveFiles(shared, SyncFiles.CUSTOM_CSP_PATH);
            if (actualCustomCsp < expectedCustomCsp) appendWarning(warning, "站点注入文件不完整");
        } catch (Throwable e) {
            appendWarning(warning, "站点注入文件无法校验");
        }
        int expectedWebHomePrefs = integer(object, "webHomeExtensionPrefs");
        if (backup.getWebHomeExtensionPreferenceCount() < expectedWebHomePrefs) appendWarning(warning, "WebHome 扩展配置不完整");
        int expectedWebHomeSources = integer(object, "webHomeExtensionSources");
        if (backup.getWebHomeExtensionSourceCount() < expectedWebHomeSources) appendWarning(warning, "WebHome 扩展源不完整");
        if (warning.length() > 0) SpiderDebug.log("backup", "restore manifest warning=%s", warning);
        return warning.toString();
    }

    private static void appendWarning(StringBuilder builder, String message) {
        if (builder.length() > 0) builder.append("、");
        builder.append(message);
    }

    private static int integer(JsonObject object, String key) {
        try {
            return object.has(key) ? Math.max(0, object.get(key).getAsInt()) : 0;
        } catch (Throwable e) {
            return 0;
        }
    }

    private static String string(JsonObject object, String key) {
        try {
            return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : "";
        } catch (Throwable e) {
            return "";
        }
    }

    private static void addAppFiles(ZipOutputStream output, File root, File file, Counter counter, boolean automatic, Set<String> completeFamilies) throws IOException {
        if (file == null || skipAppFile(root, file, automatic)) return;
        String relative = root.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/');
        if (java.nio.file.Files.isSymbolicLink(file.toPath())) {
            // 链接本身入备份、绝不跟随：跟随会重复抄目标、成环，甚至抄到应用外。
            try {
                if (isKnownAppFamily(appFamilyOf(relative))) completeFamilies.add(appFamilyOf(relative));
                addBytes(output, APP_LINKS + relative,
                        linkTargetForBackup(root, file).getBytes(StandardCharsets.UTF_8), counter);
            } catch (IOException ignored) {
                // 单条坏链接跳过，不能拖垮整份备份。
            }
            return;
        }
        if (!file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) addAppFiles(output, root, child, counter, automatic, completeFamilies);
            return;
        }
        if (!file.isFile()) return;
        if (isKnownAppFamily(appFamilyOf(relative))) completeFamilies.add(appFamilyOf(relative));
        addFile(output, APP_FILES + relative, file, counter);
    }

    private static long appFilesSize(File root, File file, boolean automatic) {
        if (file == null || skipAppFile(root, file, automatic)) return 0;
        if (java.nio.file.Files.isSymbolicLink(file.toPath())) {
            try {
                return linkTargetForBackup(root, file).length();
            } catch (IOException ignored) {
                return 0;
            }
        }
        if (!file.exists()) return 0;
        if (file.isFile()) return file.length();
        long size = 0;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) size += appFilesSize(root, child, automatic);
        return size;
    }

    /**
     * 链接目标入备份的形态：指向 files/ 内部的绝对链接（如 lab/bin 里的包命令
     * 链接）改写成相对链接，换机/换用户目录后仍指向恢复出的同一文件；
     * rootfs 里的 guest 绝对链接（/usr/bin/...）与相对链接原样保留。
     */
    private static String linkTargetForBackup(File root, File file) throws IOException {
        java.nio.file.Path target = java.nio.file.Files.readSymbolicLink(file.toPath());
        if (target.isAbsolute()) {
            java.nio.file.Path normalized = target.normalize();
            for (java.nio.file.Path base : new java.nio.file.Path[]{
                    root.toPath().toAbsolutePath().normalize(),
                    root.getCanonicalFile().toPath()}) {
                if (normalized.startsWith(base)) {
                    return file.getParentFile().toPath().toAbsolutePath().normalize()
                            .relativize(normalized).toString();
                }
            }
        }
        return target.toString();
    }

    /**
     * 校验链接目标并返回实际要建的目标；越界/不合法返回 null。
     * 暂存校验阶段先用它 dry-run，应用阶段 restoreLink 再真正建链接。
     */
    private static String effectiveLinkTarget(String relative, String linkTarget, File root) {
        try {
            if (linkTarget == null || linkTarget.isEmpty() || linkTarget.indexOf(0) >= 0) return null;
            File parent = new File(root, relative).getParentFile();
            if (parent == null) return null;
            java.nio.file.Path target = java.nio.file.Paths.get(linkTarget);
            if (target.isAbsolute()) {
                java.nio.file.Path normalized = target.normalize();
                if (normalized.startsWith(root.toPath()))
                    return parent.toPath().relativize(normalized).toString();
                return isGuestRootfsLink(relative, linkTarget) ? linkTarget : null;
            }
            java.nio.file.Path resolved = parent.toPath().resolve(target).normalize();
            return resolved.startsWith(root.toPath()) ? linkTarget : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 恢复一条 app-links 链接；目标越界或建不了返回 false，由调用方决定回滚。 */
    private static boolean restoreLink(String relative, String linkTarget) {
        try {
            File root = Path.files().getCanonicalFile();
            File link = new File(root, relative);
            File parent = link.getParentFile();
            if (parent == null) return false;
            if (!parent.exists() && !parent.mkdirs()) return false;
            if (!inside(root, parent.getCanonicalFile())) return false;
            String effective = effectiveLinkTarget(relative, linkTarget, root);
            if (effective == null) return false;
            if (java.nio.file.Files.isSymbolicLink(link.toPath()) || link.isFile()) {
                if (!link.delete()) return false;
            } else if (link.exists()) {
                return false;
            }
            java.nio.file.Files.createSymbolicLink(link.toPath(), java.nio.file.Paths.get(effective));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** lab rootfs 内的 guest 绝对链接（proot 里解析），不指向宿主敏感路径。 */
    private static boolean isGuestRootfsLink(String relative, String linkTarget) {
        String[] parts = relative.split("/");
        if (parts.length < 4 || !"lab".equals(parts[0]) || !"rootfs".equals(parts[2])) return false;
        return !linkTarget.startsWith("/data/") && !linkTarget.startsWith("/system/")
                && !linkTarget.startsWith("/storage/") && !linkTarget.startsWith("/sdcard/");
    }

    private static boolean skipAppFile(File root, File file, boolean automatic) {
        String relative = root.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/');
        return skipAppFileRelative(relative, java.nio.file.Files.isSymbolicLink(file.toPath()), automatic);
    }

    static boolean skipAppFileRelative(String relative, boolean symlink) {
        return skipAppFileRelative(relative, symlink, false);
    }

    static boolean skipAppFileRelative(String relative, boolean symlink, boolean automatic) {
        if (relative.isEmpty()) return false;
        String first = relative.contains("/") ? relative.substring(0, relative.indexOf('/')) : relative;
        // 自动备份排除整个 lab 树（rootfs 是体积大头）；lab_local_config.json
        // 是独立文件不在 lab/ 下，照常备份。手动完整备份保留 lab。
        if (automatic && "lab".equals(first)) return true;
        if ("mpv".equals(first)) return "mpv/subfont.ttf".equalsIgnoreCase(relative);
        if (first.startsWith("wallpaper_") && !"wallpaper_cache".equals(first)) return false;
        // 用户数据目录随完整备份走，漏掉任何一个恢复后都是“设置还在、文件没了”：
        // home_themes/theme_fonts 主题结构与标题字体、plugins 导入的插件包、
        // fonts 弹幕字体、localSource 本地源设置、cat_source_imports 导入的配置
        // 文件（配置 url 直接指向它）、lab_local_config.json 实验室本地配置。
        if ("home_themes".equals(first) || "theme_fonts".equals(first)
                || "plugins".equals(first) || "fonts".equals(first)
                || "localSource".equals(first) || "cat_source_imports".equals(first)
                || "lab_local_config.json".equals(relative)) return false;
        if ("lab".equals(first)) {
            // 已安装的实验室包（lab/<包名>/，含 rootfs）是用户数据要备份；
            // lab/bin 下的 7zz/proot 运行时可由 assets 再生，且普通文件恢复后
            // 没 +x、版本标记又会让 ensure7z 误判已就绪，必须跳过。bin 里的
            // 包命令符号链接不在再生之列，保留（走 app-links）。
            if (relative.startsWith("lab/bin/proot/")) return true;
            if (relative.startsWith("lab/bin/")) return !symlink;
            return false;
        }
        return true;
    }

    private static void addBytes(ZipOutputStream output, String name, byte[] data, Counter counter) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(System.currentTimeMillis());
        output.putNextEntry(entry);
        output.write(data);
        output.closeEntry();
        counter.add(data.length);
        if (name.startsWith(APP_LINKS)) {
            counter.appLinkCount++;
            digestAppEntry(counter.appDigest, name, data);
        }
    }

    private static void addFile(ZipOutputStream output, String name, File file, Counter counter) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(file.lastModified());
        output.putNextEntry(entry);
        boolean appEntry = name.startsWith(APP_FILES);
        if (appEntry) {
            counter.appFileCount++;
            counter.appDigest.update(name.getBytes(StandardCharsets.UTF_8));
            counter.appDigest.update((byte) 0);
        }
        byte[] buffer = new byte[BUFFER_SIZE];
        try (FileInputStream input = new FileInputStream(file)) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
                counter.add(read);
                if (appEntry) counter.appDigest.update(buffer, 0, read);
            }
        }
        output.closeEntry();
        if (appEntry) counter.appDigest.update((byte) 0);
    }

    /** app 条目校验和的统一喂法：条目名 + NUL + 内容 + NUL，创建/恢复同序同法。 */
    private static void digestAppEntry(MessageDigest digest, String name, byte[] data) {
        digest.update(name.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) 0);
        digest.update(data);
        digest.update((byte) 0);
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sha256Hex(byte[] data) {
        return hex(newDigest().digest(data));
    }

    private static String sha256Hex(File file) throws IOException {
        MessageDigest digest = newDigest();
        byte[] buffer = new byte[BUFFER_SIZE];
        try (BufferedInputStream input = new BufferedInputStream(new FileInputStream(file), BUFFER_SIZE)) {
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        return hex(digest.digest());
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) result.append(String.format(Locale.ROOT, "%02x", value));
        return result.toString();
    }

    private static byte[] readEntry(ZipInputStream input, byte[] buffer) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int read;
        while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
        return output.toByteArray();
    }

    private static File extractTemp(ZipInputStream input, File stage, String name, byte[] buffer) throws IOException {
        File file = new File(stage, name);
        try (BufferedOutputStream output = new BufferedOutputStream(new FileOutputStream(file), BUFFER_SIZE)) {
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
        }
        return file;
    }

    private static void copyEntryDigest(ZipInputStream input, File target, byte[] buffer,
                                        MessageDigest digest, String entryName) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs())
            throw new IOException("无法创建暂存目录: " + parent);
        digest.update(entryName.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) 0);
        try (BufferedOutputStream output = new BufferedOutputStream(new FileOutputStream(target), BUFFER_SIZE)) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
                digest.update(buffer, 0, read);
            }
        }
        digest.update((byte) 0);
    }

    private static boolean isZip(File file) throws IOException {
        if (file == null || !file.isFile() || file.length() < 4) return false;
        try (FileInputStream input = new FileInputStream(file)) {
            return input.read() == 'P' && input.read() == 'K';
        }
    }

    private static String safe(String path) {
        if (path == null) return "";
        String value = path.replace('\\', '/');
        while (value.startsWith("/")) value = value.substring(1);
        if (value.isEmpty() || value.equals("..") || value.contains("../") || value.contains("/..")) return "";
        return value;
    }

    private static boolean inside(File root, File file) throws IOException {
        String base = root.getCanonicalPath();
        String path = file.getCanonicalPath();
        return path.equals(base) || path.startsWith(base + File.separator);
    }

    private static void notifyProgress(Progress progress, String stage, int percent, long bytes, long total) {
        if (progress != null) progress.onProgress(stage, percent, bytes, total);
    }

    public interface Progress {

        void onProgress(String stage, int percent, long bytes, long total);
    }

    public static final class CreatedBackup {

        private final File file;
        private final CreateResult result;

        CreatedBackup(File file, CreateResult result) {
            this.file = file;
            this.result = result;
        }

        public File getFile() {
            return file;
        }

        public CreateResult getResult() {
            return result;
        }

        public boolean hasWarning() {
            return result != null && result.hasWarning();
        }
    }


    public static final class CreateResult {

        public final String warning;

        CreateResult(String warning) {
            this.warning = warning == null ? "" : warning;
        }

        public boolean hasWarning() {
            return !warning.isEmpty();
        }
    }

    private static final class Counter {

        private final long total;
        private final Progress progress;
        private final MessageDigest appDigest = newDigest();
        private long written;
        private int appFileCount;
        private int appLinkCount;

        private Counter(long total, Progress progress) {
            this.total = total;
            this.progress = progress;
        }

        private void add(long size) {
            written += size;
            int percent = total <= 0 ? 40 : 40 + (int) Math.min(55, written * 55 / total);
            notifyProgress(progress, "写入完整备份", percent, written, total);
        }
    }

    public static final class RestoreResult {

        public final int sharedFiles;
        public final int loginFiles;
        public final int appFiles;
        public final boolean legacy;
        public final String warning;

        private RestoreResult(int sharedFiles, int loginFiles, int appFiles, boolean legacy, String warning) {
            this.sharedFiles = sharedFiles;
            this.loginFiles = loginFiles;
            this.appFiles = appFiles;
            this.legacy = legacy;
            this.warning = warning == null ? "" : warning;
        }

        public int fileCount() {
            return sharedFiles + loginFiles + appFiles;
        }

        public boolean hasWarning() {
            return !warning.isEmpty();
        }
    }
}
