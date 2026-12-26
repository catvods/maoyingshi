package com.github.maoyingshi.osc.tv.vodplus;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * VodPlus 模块落盘与注册表：files/vodplus/modules/<id>/ 存包内容，
 * registry.json 记启用状态与发布者指纹。同 ID 更新必须同密钥、版本不倒退；
 * 卸载保留模块数据目录（data/），与协议一致。
 */
public final class VpStore {

    public static final class Record {
        public String id;
        public boolean enabled = true;
        public String fingerprint = "";
        public int versionCode;
        public String version = "";
        public boolean defaultHome;
        public VpManifest manifest;
    }

    private final Context context;
    private final File root;
    private final File registryFile;

    public VpStore(Context context) {
        this.context = context.getApplicationContext();
        root = new File(this.context.getFilesDir(), "vodplus");
        registryFile = new File(root, "registry.json");
    }

    /** 模块 ID 合法形态：点分段，每段字母数字开头；拒绝 "."/".." 等路径穿越段。 */
    public static boolean isValidId(String id) {
        return id != null && id.length() <= 128
                && id.matches("[A-Za-z0-9][A-Za-z0-9_-]*(\\.[A-Za-z0-9][A-Za-z0-9_-]*)*");
    }

    public File moduleDir(String id) {
        if (!isValidId(id)) throw new IllegalArgumentException("模块 ID 不合法: " + id);
        File modules = new File(root, "modules");
        File dir = new File(modules, id);
        try {
            String parent = modules.getCanonicalPath();
            if (!dir.getCanonicalPath().startsWith(parent + File.separator)) {
                throw new IllegalArgumentException("模块 ID 路径越界: " + id);
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("模块 ID 路径无效: " + id, e);
        }
        return dir;
    }
    public File packageDir(String id) { return new File(moduleDir(id), "package"); }
    public File dataDir(String id) { return new File(moduleDir(id), "data"); }
    public File assetsDir(String id) { return new File(packageDir(id), "assets"); }
    public File nativeDir(String id) { return new File(packageDir(id), "lib"); }
    /** 模块缓存根（宿主 cacheDir 下）：系统清缓存可清，模块卸载时删，不进 data/。 */
    /** 当前激活包的 module.vpm（安装时由已验签条目重组落盘，供 env.archive()）。 */
    public File archiveFile(String id) { return new File(moduleDir(id), "module.vpm"); }
    public File cacheDir(String id) {
        if (!isValidId(id)) throw new IllegalArgumentException("模块 ID 不合法: " + id);
        return new File(new File(context.getCacheDir(), "vodplus"), id);
    }

    public synchronized List<Record> records() {
        List<Record> out = new ArrayList<>();
        JSONObject registry = readRegistry();
        JSONArray arr = registry.optJSONArray("modules");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Record r = new Record();
            r.id = o.optString("id", "");
            if (!isValidId(r.id)) continue; // 注册表被改坏/旧穿越 ID：跳过不崩全表
            r.enabled = o.optBoolean("enabled", true);
            r.fingerprint = o.optString("fingerprint", "");
            r.versionCode = o.optInt("versionCode", 0);
            r.version = o.optString("version", "");
            r.defaultHome = o.optBoolean("defaultHome", false);
            File manifestFile = new File(packageDir(r.id), "manifest.json");
            if (!manifestFile.isFile()) continue;
            try {
                r.manifest = new VpManifest(new JSONObject(readText(manifestFile)));
            } catch (Exception ignored) {
                continue;
            }
            out.add(r);
        }
        return out;
    }

    public synchronized Record record(String id) {
        for (Record r : records()) if (r.id.equals(id)) return r;
        return null;
    }

    /** 安装已校验包。返回是否为更新。 */
    public synchronized boolean install(VpPackage.Verified verified) throws Exception {
        VpManifest manifest = verified.manifest;
        Record existing = record(manifest.id);
        boolean update = existing != null;
        if (update) {
            if (!existing.fingerprint.equals(verified.fingerprint)
                    && !existing.fingerprint.equals(verified.previousFingerprint)) {
                throw new IOException("更新包发布者与已安装不一致，已拒绝（无有效 publisherTransition 迁移凭证）");
            }
            if (manifest.versionCode < existing.versionCode) {
                throw new IOException("版本不得倒退：" + manifest.version + " < 已安装 " + existing.version);
            }
        }
        File staging = new File(moduleDir(manifest.id), "package.tmp");
        deleteTree(staging);
        staging.mkdirs();
        String stagingPath = staging.getCanonicalPath();
        for (Map.Entry<String, byte[]> e : verified.entries.entrySet()) {
            File target = new File(staging, e.getKey()).getCanonicalFile();
            if (!target.getPath().startsWith(stagingPath + File.separator)) {
                throw new IOException("包内路径越界：" + e.getKey());
            }
            File parent = target.getParentFile();
            if (parent != null) parent.mkdirs();
            try (FileOutputStream out = new FileOutputStream(target)) {
                out.write(e.getValue());
            }
            // dex 只读，避免被篡改后加载（Android 14+ 对可写 dex 有限制）
            if (e.getKey().endsWith(".dex")) target.setReadOnly();
        }
        File packageDir = packageDir(manifest.id);
        deleteTree(packageDir);
        if (!staging.renameTo(packageDir)) throw new IOException("模块落盘失败");
        writeArchive(manifest.id, verified);
        dataDir(manifest.id).mkdirs();

        JSONObject registry = readRegistry();
        JSONArray arr = registry.optJSONArray("modules");
        if (arr == null) arr = new JSONArray();
        JSONArray next = new JSONArray();
        boolean replaced = false;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && manifest.id.equals(o.optString("id", ""))) {
                o.put("fingerprint", verified.fingerprint);
                o.put("versionCode", manifest.versionCode);
                o.put("version", manifest.version);
                next.put(o);
                replaced = true;
            } else if (o != null) {
                next.put(o);
            }
        }
        if (!replaced) {
            JSONObject o = new JSONObject();
            o.put("id", manifest.id);
            o.put("enabled", true);
            o.put("fingerprint", verified.fingerprint);
            o.put("versionCode", manifest.versionCode);
            o.put("version", manifest.version);
            next.put(o);
        }
        registry.put("modules", next);
        writeRegistry(registry);
        return update;
    }

    /** 把已验签条目重组为 module.vpm 只读落盘；失败不阻断安装（archive 回落 package 目录）。 */
    private void writeArchive(String id, VpPackage.Verified verified) {
        File tmp = new File(moduleDir(id), "module.vpm.tmp");
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(new FileOutputStream(tmp))) {
            for (Map.Entry<String, byte[]> e : verified.entries.entrySet()) {
                zip.putNextEntry(new java.util.zip.ZipEntry(e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
        } catch (Exception ignored) {
            tmp.delete();
            return;
        }
        File target = archiveFile(id);
        target.setWritable(true);
        if (!tmp.renameTo(target)) { tmp.delete(); return; }
        target.setReadOnly();
    }

    public synchronized void setEnabled(String id, boolean enabled) throws Exception {
        updateRecord(id, o -> o.put("enabled", enabled));
    }

    public synchronized void setDefaultHome(String id, boolean value) throws Exception {
        JSONObject registry = readRegistry();
        JSONArray arr = registry.optJSONArray("modules");
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            boolean target = value && id.equals(o.optString("id", ""));
            o.put("defaultHome", target);
            if (id.equals(o.optString("id", ""))) o.put("homeFailures", 0);
        }
        writeRegistry(registry);
    }

    /** 默认首页连续失败上限：达到即自动解除接管，回落官方首页。 */
    public static final int HOME_FAILURE_LIMIT = 3;

    /**
     * 记录一次默认首页打开失败；连续达到上限自动解除 defaultHome。
     * 返回是否已自动解除。成功打开时由 clearHomeFailures 清零。
     */
    public synchronized boolean noteHomeFailure(String id) {
        try {
            JSONObject registry = readRegistry();
            JSONArray arr = registry.optJSONArray("modules");
            if (arr == null) return false;
            boolean released = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null || !id.equals(o.optString("id", ""))) continue;
                int failures = o.optInt("homeFailures", 0) + 1;
                if (failures >= HOME_FAILURE_LIMIT && o.optBoolean("defaultHome", false)) {
                    o.put("defaultHome", false);
                    o.put("homeFailures", 0);
                    released = true;
                } else {
                    o.put("homeFailures", failures);
                }
            }
            writeRegistry(registry);
            return released;
        } catch (Exception ignored) {
            return false;
        }
    }

    public synchronized void clearHomeFailures(String id) {
        try {
            JSONObject registry = readRegistry();
            JSONArray arr = registry.optJSONArray("modules");
            if (arr == null) return;
            boolean changed = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && id.equals(o.optString("id", ""))
                        && o.optInt("homeFailures", 0) != 0) {
                    o.put("homeFailures", 0);
                    changed = true;
                }
            }
            if (changed) writeRegistry(registry);
        } catch (Exception ignored) {
        }
    }

    /** 卸载：删包、缓存与注册，保留 data/ 模块数据（外部/noBackup 文件同样保留）。 */
    public synchronized void uninstall(String id) throws Exception {
        deleteTree(packageDir(id));
        deleteTree(archiveFile(id));
        deleteTree(cacheDir(id));
        JSONObject registry = readRegistry();
        JSONArray arr = registry.optJSONArray("modules");
        JSONArray next = new JSONArray();
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !id.equals(o.optString("id", ""))) next.put(o);
        }
        registry.put("modules", next);
        writeRegistry(registry);
    }

    private interface RecordEdit { void apply(JSONObject o) throws Exception; }

    private void updateRecord(String id, RecordEdit edit) throws Exception {
        JSONObject registry = readRegistry();
        JSONArray arr = registry.optJSONArray("modules");
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && id.equals(o.optString("id", ""))) edit.apply(o);
        }
        writeRegistry(registry);
    }

    private JSONObject readRegistry() {
        try {
            if (registryFile.isFile()) return new JSONObject(readText(registryFile));
        } catch (Exception ignored) {
        }
        return new JSONObject();
    }

    private void writeRegistry(JSONObject registry) throws Exception {
        root.mkdirs();
        File tmp = new File(root, "registry.json.tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(registry.toString().getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(registryFile)) {
            try (FileOutputStream out = new FileOutputStream(registryFile)) {
                out.write(registry.toString().getBytes(StandardCharsets.UTF_8));
            }
            tmp.delete();
        }
    }

    static String readText(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        file.setWritable(true);
        file.delete();
    }
}
