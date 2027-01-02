package com.github.maoyingshi.osc.tv.module;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ModuleInstallerTest {

    private File tempRoot;
    private File modulesRoot;

    @Before
    public void setUp() throws Exception {
        tempRoot = Files.createTempDirectory("module-installer-test-").toFile();
        modulesRoot = new File(tempRoot, "modules");
        modulesRoot.mkdirs();
    }

    @After
    public void tearDown() {
        ModuleVerifierTest.deleteRecursive(tempRoot);
    }

    @Test
    public void installValidSingleZip() throws Exception {
        File zip = moduleZip("mpv", "arm64-v8a", 560, 560,
                Map.of("libmpv.so", "fake-so-bytes".getBytes(StandardCharsets.UTF_8)));
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(zip, modulesRoot, "arm64-v8a", 560);
        assertEquals(1, results.size());
        assertTrue(results.get(0).success);
        assertEquals("mpv", results.get(0).moduleId);
        assertTrue(new File(modulesRoot, "mpv/libmpv.so").isFile());
        assertTrue(new File(modulesRoot, "mpv/manifest.json").isFile());
    }

    @Test
    public void installRejectsStaleContentVersionAndKeepsOldModule() throws Exception {
        // 已装 MPV 第 2 代时，镜像/本地旧包（内容版本 1、无字段旧包
        // 同理）必须拒收且保留已装新组件，不能装回旧内容。
        File good = moduleZip("mpv", "arm64-v8a", 560, 560,
                Map.of("libmpv.so", "new".getBytes(StandardCharsets.UTF_8)));
        assertTrue(ModuleInstaller.installZip(good, modulesRoot, "arm64-v8a", 560)
                .get(0).success);
        Map<String, byte[]> files =
                Map.of("libmpv.so", "old".getBytes(StandardCharsets.UTF_8));
        ModuleManifest staleManifest =
                manifestWithFiles("mpv", "arm64-v8a", 560, 560, files);
        staleManifest.contentVersion = 1;
        File stale = writeModuleZip(new File(tempRoot, "module-mpv-stale.zip"),
                staleManifest, files);
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(stale, modulesRoot, "arm64-v8a", 560);
        assertFalse(results.get(0).success);
        assertTrue(results.get(0).error.contains("内容版本"));
        assertEquals("new", Files.readString(
                new File(modulesRoot, "mpv/libmpv.so").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void installRejectsShaMismatchAndKeepsOldModule() throws Exception {
        // 先装一个好的，再用 sha 错的包覆盖安装：旧模块必须原样保留。
        File good = moduleZip("mpv", "arm64-v8a", 560, 560,
                Map.of("libmpv.so", "good".getBytes(StandardCharsets.UTF_8)));
        assertTrue(ModuleInstaller.installZip(good, modulesRoot, "arm64-v8a", 560)
                .get(0).success);
        File bad = badShaZip("mpv", "arm64-v8a", 560, 560,
                Map.of("libmpv.so", "tampered".getBytes(StandardCharsets.UTF_8)));
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(bad, modulesRoot, "arm64-v8a", 560);
        assertFalse(results.get(0).success);
        assertTrue(results.get(0).error.contains("sha256"));
        assertEquals("good", Files.readString(
                new File(modulesRoot, "mpv/libmpv.so").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void installRejectsPythonPackageWithoutSonameAndKeepsOld() throws Exception {
        // Python 合并组件：旧包 libpython3.10.so 缺 SONAME 时文件与
        // sha256 都对，此前能装成功、装完却被判损坏，点重新下载
        // 无限循环。安装时必须拒收且不覆盖已装模块。
        File good = moduleZip("python", "arm64-v8a", 560, 560,
                mergedPythonFiles(true));
        assertTrue(ModuleInstaller.installZip(good, modulesRoot, "arm64-v8a", 560)
                .get(0).success);
        File stale = moduleZip("python", "arm64-v8a", 560, 560,
                mergedPythonFiles(false));
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(stale, modulesRoot, "arm64-v8a", 560);
        assertFalse(results.get(0).success);
        assertTrue(results.get(0).error.contains("SONAME"));
        assertEquals(elfWithSoname("libpython3.10.so").length,
                new File(modulesRoot, "python/libpython3.10.so").length());
    }

    @Test
    public void installAcceptsPythonPackageWithSoname() throws Exception {
        File zip = moduleZip("python", "arm64-v8a", 560, 560,
                mergedPythonFiles(true));
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(zip, modulesRoot, "arm64-v8a", 560);
        assertTrue(results.get(0).success);
        assertTrue(new File(modulesRoot, "python/libpython3.10.so").isFile());
    }

    @Test
    public void installRejectsLegacyRuntimeOnlyPythonPackage() throws Exception {
        // 旧版只有运行时的 Python 分包不能装成半成品：明确拒收并
        // 引导只重下合并包，已装合并组件不被覆盖。
        File good = moduleZip("python", "arm64-v8a", 560, 560,
                mergedPythonFiles(true));
        assertTrue(ModuleInstaller.installZip(good, modulesRoot, "arm64-v8a", 560)
                .get(0).success);
        Map<String, byte[]> runtimeOnly = new LinkedHashMap<>(mergedPythonFiles(true));
        runtimeOnly.keySet().removeIf(name -> name.startsWith("site-packages/"));
        File legacy = moduleZip("python", "arm64-v8a", 560, 560, runtimeOnly);
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(legacy, modulesRoot, "arm64-v8a", 560);
        assertFalse(results.get(0).success);
        assertTrue(results.get(0).error.contains("合并 Python"));
        assertTrue(new File(modulesRoot,
                "python/site-packages/chaquopy/lib/libopenblas.so").isFile());
    }

    @Test
    public void installSkipsLegacyPythonExtPackage() throws Exception {
        // 旧扩展分包内容已并入合并 Python：跳过不落盘、不复活
        // 已删除的组件目录；结果是 skipped 三态而非成功，单独
        // 导入凭 note 明确提示改下 Python 组件，不报安装成功。
        File zip = moduleZip("python_ext", "arm64-v8a", 560, 560,
                Map.of("site-packages/chaquopy/lib/libopenblas.so",
                        elfWithSoname("libopenblas.so")));
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(zip, modulesRoot, "arm64-v8a", 560);
        assertFalse(results.get(0).success);
        assertTrue(results.get(0).skipped);
        assertTrue(results.get(0).note.contains("已并入 Python 组件"));
        assertTrue(results.get(0).note.contains("请下载 Python 组件"));
        assertFalse(new File(modulesRoot, "python_ext").exists());
    }

    @Test
    public void totalBundleSkipsLegacyExtAndRetiresOldExtDir() throws Exception {
        // 总包含合并 Python + 旧扩展分包：Python 装成功、扩展
        // 跳过不计数；已装旧扩展目录在 Python 装成功后立即退役
        // 改名（.old-python_ext-merged-*），不等下次启动迁移。
        File extDir = new File(modulesRoot, "python_ext/site-packages");
        assertTrue(extDir.mkdirs());
        Files.write(new File(extDir, "old.py").toPath(),
                "x".getBytes(StandardCharsets.UTF_8));
        File pythonInner = moduleZip("python", "arm64-v8a", 560, 560,
                mergedPythonFiles(true));
        File extInner = moduleZip("python_ext", "arm64-v8a", 560, 560,
                Map.of("site-packages/chaquopy/lib/libopenblas.so",
                        elfWithSoname("libopenblas.so")));
        File total = totalZip(List.of(
                new InnerSpec("python", pythonInner),
                new InnerSpec("python_ext", extInner)));
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(total, modulesRoot, "arm64-v8a", 560);
        assertTrue(find(results, "python").success);
        assertTrue(find(results, "python_ext").skipped);
        assertFalse(find(results, "python_ext").success);
        assertFalse(new File(modulesRoot, "python_ext").exists());
        File[] retired = modulesRoot.listFiles((dir, name) ->
                ModuleInstaller.isMergedRetiredDirName(name));
        assertTrue(retired != null && retired.length == 1);
    }

    /** 合并 Python 关键文件全集（libpython SONAME 可开关模拟旧包）。 */
    private static Map<String, byte[]> mergedPythonFiles(boolean libpythonSoname) {
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (String name : ModuleDefinition.PYTHON.files) {
            if ("chaquopy-assets.zip".equals(name)) {
                files.put(name, "assets".getBytes(StandardCharsets.UTF_8));
            } else if ("libpython3.10.so".equals(name)) {
                files.put(name, elfWithSoname(
                        libpythonSoname ? "libpython3.10.so" : null));
            } else {
                String leaf = name.substring(name.lastIndexOf('/') + 1);
                files.put(name, elfWithSoname(leaf));
            }
        }
        return files;
    }

    @Test
    public void reinstallReplacesAtomicallyAndLeavesNoBackup() throws Exception {
        File first = moduleZip("mpv", "arm64-v8a", 560, 560,
                Map.of("libmpv.so", "first".getBytes(StandardCharsets.UTF_8)));
        assertTrue(ModuleInstaller.installZip(first, modulesRoot, "arm64-v8a", 560)
                .get(0).success);
        File second = moduleZip("mpv", "arm64-v8a", 560, 560,
                Map.of("libmpv.so", "second".getBytes(StandardCharsets.UTF_8)));
        assertTrue(ModuleInstaller.installZip(second, modulesRoot, "arm64-v8a", 560)
                .get(0).success);
        assertEquals("second", Files.readString(
                new File(modulesRoot, "mpv/libmpv.so").toPath(), StandardCharsets.UTF_8));
        File[] leftovers = modulesRoot.listFiles((dir, name) ->
                name.startsWith(".old-") || name.startsWith(".ready-"));
        assertTrue(leftovers == null || leftovers.length == 0);
    }

    /** 合成最小 ELF64 小端（PT_LOAD 全文件 + PT_DYNAMIC），soname 可空。 */
    private static byte[] elfWithSoname(String soname) {
        byte[] dynstr = ("\0libc.so\0" + (soname == null ? "" : soname + "\0"))
                .getBytes(StandardCharsets.UTF_8);
        int ehsize = 64;
        int phentsize = 56;
        int phnum = 2;
        int dynOffset = ehsize + phentsize * phnum;
        int dynEntries = soname == null ? 4 : 5;
        int dynSize = dynEntries * 16;
        int dynstrOffset = dynOffset + dynSize;
        int total = dynstrOffset + dynstr.length;
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(total)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN);
        buf.put(0, (byte) 0x7F).put(1, (byte) 'E').put(2, (byte) 'L').put(3, (byte) 'F');
        buf.put(4, (byte) 2);
        buf.put(5, (byte) 1);
        buf.putLong(32, ehsize);
        buf.putShort(54, (short) phentsize);
        buf.putShort(56, (short) phnum);
        int ph = ehsize;
        buf.putInt(ph, 1);
        buf.putInt(ph + 4, 5);
        buf.putLong(ph + 32, total);
        buf.putLong(ph + 40, total);
        buf.putLong(ph + 48, 0x1000);
        ph += phentsize;
        buf.putInt(ph, 2);
        buf.putInt(ph + 4, 6);
        buf.putLong(ph + 8, dynOffset);
        buf.putLong(ph + 16, dynOffset);
        buf.putLong(ph + 24, dynOffset);
        buf.putLong(ph + 32, dynSize);
        buf.putLong(ph + 40, dynSize);
        buf.putLong(ph + 48, 8);
        int pos = dynOffset;
        pos = putDyn(buf, pos, 1, 1);
        pos = putDyn(buf, pos, 5, dynstrOffset);
        pos = putDyn(buf, pos, 10, dynstr.length);
        if (soname != null) pos = putDyn(buf, pos, 14, 9);
        putDyn(buf, pos, 0, 0);
        buf.position(dynstrOffset);
        buf.put(dynstr);
        return buf.array();
    }

    private static int putDyn(java.nio.ByteBuffer buf, int pos, long tag, long val) {
        buf.putLong(pos, tag);
        buf.putLong(pos + 8, val);
        return pos + 16;
    }

    @Test
    public void installRejectsAbiMismatch() throws Exception {
        File zip = moduleZip("mpv", "armeabi-v7a", 560, 560,
                Map.of("libmpv.so", "x".getBytes(StandardCharsets.UTF_8)));
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(zip, modulesRoot, "arm64-v8a", 560);
        assertFalse(results.get(0).success);
        assertTrue(results.get(0).error.contains("ABI"));
        assertFalse(new File(modulesRoot, "mpv").exists());
    }

    @Test
    public void installRejectsExpiredVersionBinding() throws Exception {
        File zip = moduleZip("mpv", "arm64-v8a", 550, 559,
                Map.of("libmpv.so", "x".getBytes(StandardCharsets.UTF_8)));
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(zip, modulesRoot, "arm64-v8a", 560);
        assertFalse(results.get(0).success);
        assertTrue(results.get(0).error.contains("App"));
        assertFalse(new File(modulesRoot, "mpv").exists());
    }

    @Test
    public void installRejectsZipWithoutManifest() throws Exception {
        File zip = new File(tempRoot, "empty.zip");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("random.txt"));
            out.write("hi".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(zip, modulesRoot, "arm64-v8a", 560);
        assertFalse(results.get(0).success);
        assertTrue(results.get(0).error.contains("manifest.json"));
    }

    @Test
    public void installRejectsZipSlipName() throws Exception {
        ModuleManifest manifest = manifest("mpv", "arm64-v8a", 560, 560);
        ModuleManifest.ModuleFile entry = new ModuleManifest.ModuleFile();
        entry.name = "../evil.so";
        entry.size = 1;
        entry.sha256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        manifest.files = List.of(entry);
        File zip = new File(tempRoot, "slip.zip");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
            putEntry(out, "manifest.json", manifest.toJson().getBytes(StandardCharsets.UTF_8));
        }
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(zip, modulesRoot, "arm64-v8a", 560);
        assertFalse(results.get(0).success);
        assertFalse(new File(tempRoot, "evil.so").exists());
    }

    @Test
    public void totalBundleInstallsGoodSkipsBad() throws Exception {
        File goodInner = moduleZip("mpv", "arm64-v8a", 560, 560,
                Map.of("libmpv.so", "good".getBytes(StandardCharsets.UTF_8)));
        File badInner = badShaZip("sherpa", "arm64-v8a", 560, 560,
                Map.of("libsherpa-onnx-jni.so", "tampered".getBytes(StandardCharsets.UTF_8)));
        File total = totalZip(List.of(
                new InnerSpec("mpv", goodInner),
                new InnerSpec("sherpa", badInner)));
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(total, modulesRoot, "arm64-v8a", 560);
        // 清单只列 2 件的旧总包：其余现行组件逐个报缺项
        // （含 Exo 软解 nextlib），不再静默报成功。
        assertEquals(ModuleDefinition.ALL.size(), results.size());
        ModuleInstaller.InstallResult nextlib = find(results, "nextlib");
        assertFalse(nextlib.success);
        assertTrue(nextlib.error.contains("总包里缺少该组件"));
        ModuleInstaller.InstallResult mpv = find(results, "mpv");
        ModuleInstaller.InstallResult sherpa = find(results, "sherpa");
        assertTrue(mpv.success);
        assertFalse(sherpa.success);
        assertTrue(new File(modulesRoot, "mpv/libmpv.so").isFile());
        assertFalse(new File(modulesRoot, "sherpa").exists());
    }

    @Test
    public void totalBundleRejectsInnerWithBadTotalSha() throws Exception {
        File goodInner = moduleZip("mpv", "arm64-v8a", 560, 560,
                Map.of("libmpv.so", "good".getBytes(StandardCharsets.UTF_8)));
        File otherInner = moduleZip("sherpa", "arm64-v8a", 560, 560,
                Map.of("libsherpa-onnx-jni.so", "good".getBytes(StandardCharsets.UTF_8)));
        // 总清单里故意把 sherpa 分包的 sha256 写错：该分包失败，mpv 仍装上。
        File total = totalZip(List.of(
                new InnerSpec("mpv", goodInner),
                new InnerSpec("sherpa", otherInner, true)));
        List<ModuleInstaller.InstallResult> results =
                ModuleInstaller.installZip(total, modulesRoot, "arm64-v8a", 560);
        assertTrue(find(results, "mpv").success);
        assertFalse(find(results, "sherpa").success);
        assertTrue(find(results, "sherpa").error.contains("sha256"));
        assertTrue(new File(modulesRoot, "mpv/libmpv.so").isFile());
        assertFalse(new File(modulesRoot, "sherpa").exists());
    }

    // ---------- helpers ----------

    private static ModuleInstaller.InstallResult find(
            List<ModuleInstaller.InstallResult> results, String moduleId) {
        for (ModuleInstaller.InstallResult result : results) {
            if (moduleId.equals(result.moduleId)) return result;
        }
        throw new AssertionError("no result for " + moduleId);
    }

    private static ModuleManifest manifest(String moduleId, String abi, int min, int max) {
        ModuleManifest manifest = new ModuleManifest();
        manifest.module = moduleId;
        manifest.moduleVersion = String.valueOf(max);
        ModuleDefinition definition = ModuleDefinition.byId(moduleId);
        manifest.contentVersion = definition != null ? definition.contentVersion : 1;
        manifest.appVersionCodeMin = min;
        manifest.appVersionCodeMax = max;
        manifest.abi = abi;
        manifest.upstreamVersion = "test";
        manifest.files = new ArrayList<>();
        return manifest;
    }

    private File moduleZip(String moduleId, String abi, int min, int max,
                           Map<String, byte[]> files) throws Exception {
        return writeModuleZip(new File(tempRoot, "module-" + moduleId + ".zip"),
                manifestWithFiles(moduleId, abi, min, max, files), files);
    }

    /** 清单 sha256 故意写错的包（文件内容与清单不符）。 */
    private File badShaZip(String moduleId, String abi, int min, int max,
                           Map<String, byte[]> files) throws Exception {
        ModuleManifest manifest = manifestWithFiles(moduleId, abi, min, max, files);
        for (ModuleManifest.ModuleFile entry : manifest.files) {
            entry.sha256 = "0000000000000000000000000000000000000000000000000000000000000000";
        }
        return writeModuleZip(new File(tempRoot, "module-" + moduleId + "-bad.zip"),
                manifest, files);
    }

    private static ModuleManifest manifestWithFiles(String moduleId, String abi, int min, int max,
                                                    Map<String, byte[]> files) {
        ModuleManifest manifest = manifest(moduleId, abi, min, max);
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            ModuleManifest.ModuleFile entry = new ModuleManifest.ModuleFile();
            entry.name = file.getKey();
            entry.size = file.getValue().length;
            entry.sha256 = ModuleVerifier.sha256(file.getValue());
            manifest.files.add(entry);
        }
        return manifest;
    }

    private static File writeModuleZip(File zip, ModuleManifest manifest,
                                       Map<String, byte[]> files) throws Exception {
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
            putEntry(out, "manifest.json", manifest.toJson().getBytes(StandardCharsets.UTF_8));
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                putEntry(out, file.getKey(), file.getValue());
            }
        }
        return zip;
    }

    private static final class InnerSpec {
        final String module;
        final File zip;
        final boolean corruptTotalSha;

        InnerSpec(String module, File zip) {
            this(module, zip, false);
        }

        InnerSpec(String module, File zip, boolean corruptTotalSha) {
            this.module = module;
            this.zip = zip;
            this.corruptTotalSha = corruptTotalSha;
        }
    }

    private File totalZip(List<InnerSpec> inners) throws Exception {
        File total = new File(tempRoot, "modules-all.zip");
        ModuleInstaller.TotalManifest manifest = new ModuleInstaller.TotalManifest();
        manifest.modules = new ArrayList<>();
        Map<String, byte[]> innerBytes = new LinkedHashMap<>();
        for (InnerSpec inner : inners) {
            byte[] bytes = Files.readAllBytes(inner.zip.toPath());
            innerBytes.put(inner.zip.getName(), bytes);
            ModuleInstaller.TotalManifest.TotalEntry entry =
                    new ModuleInstaller.TotalManifest.TotalEntry();
            entry.file = inner.zip.getName();
            entry.module = inner.module;
            entry.size = bytes.length;
            entry.sha256 = inner.corruptTotalSha
                    ? "0000000000000000000000000000000000000000000000000000000000000000"
                    : ModuleVerifier.sha256(bytes);
            manifest.modules.add(entry);
        }
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(total))) {
            putEntry(out, "total-manifest.json",
                    new com.google.gson.Gson().toJson(manifest).getBytes(StandardCharsets.UTF_8));
            for (Map.Entry<String, byte[]> file : innerBytes.entrySet()) {
                putEntry(out, file.getKey(), file.getValue());
            }
        }
        return total;
    }

    private static void putEntry(ZipOutputStream out, String name, byte[] bytes) throws Exception {
        out.putNextEntry(new ZipEntry(name));
        out.write(bytes);
        out.closeEntry();
    }
}
