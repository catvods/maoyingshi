package com.github.maoyingshi.osc.tv.chaquo;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 读 ELF 共享库的 DT_SONAME（纯 Java，ELF32/64 小端）。
 *
 * <p>背景：Chaquopy 的 {@code libpython3.10.so} 原生没有 DT_SONAME。库在
 * APK 内时依赖方靠 linker 在 nativeLibraryDir 按文件名找到它；拆成可选
 * 模块后库在 app 私有模块目录，不在 linker 搜索路径里，
 * {@code System.load(绝对路径)} 预载后依赖方（libchaquopy_java.so、
 * bootstrap/stdlib 扩展）按 DT_NEEDED 名字查已载入库时因无 SONAME
 * 匹配不上，真机报 {@code dlopen failed: library "libpython3.10.so"
 * not found ... in namespace clns-*}。打包时由 app/build.gradle 的
 * patchelf 步给确认缺 SONAME 的模块库补 SONAME=文件名（已有不动，
 * 读失败中止打包；{@code scripts/patch_elf_soname.py} 已废弃、仅作
 * 无 patchelf 环境的手工工具，不再被构建调用）；本类供运行时识别
 * 旧模块（python 的 libpython、dovi 的 libdovi_android、python_ext
 * 四件预载库无 SONAME）并判损坏提示重新下载，不让用户面对看不懂的
 * UnsatisfiedLinkError 或静默降级。
 */
public final class ElfSoname {

    private static final int PT_LOAD = 1;
    private static final int PT_DYNAMIC = 2;
    private static final long DT_NULL = 0;
    private static final long DT_STRSZ = 10;
    private static final long DT_STRTAB = 5;
    private static final long DT_SONAME = 14;

    /** path -> 缓存键（fileKey+length+lastModified）；soname 本体另存 CACHE_VALUE。 */
    private static final Map<String, String> CACHE_META = new HashMap<>();
    private static final Map<String, String> CACHE_VALUE = new HashMap<>();

    private ElfSoname() {
    }

    /**
     * 返回文件的 DT_SONAME；没有 SONAME、不是 ELF 或解析失败返回 null。
     * 结果按路径+fileKey（inode）+大小+修改时间缓存，模块状态判定可
     * 反复调用。两条防误判（2026-12-30「装好又损坏」排查）：
     * 解析抛异常（文件正被替换/瞬时 IO 失败）不缓存——此前把瞬时
     * 失败的 null 按大小+mtime 缓存，文件恢复后同大小同 mtime 会
     * 一直误判缺 SONAME 直到进程重启；缓存键带 fileKey，同大小
     * 同 mtime 的新文件（重装换位）也不会命中旧结论。
     */
    public static String read(File file) {
        if (file == null || !file.isFile()) return null;
        String key = file.getAbsolutePath();
        String meta = cacheMeta(file);
        synchronized (CACHE_META) {
            if (meta.equals(CACHE_META.get(key))) {
                return CACHE_VALUE.get(key);
            }
        }
        String soname;
        try {
            soname = parse(file);
        } catch (Exception e) {
            return null;
        }
        // 只缓存确证的非空 SONAME：解析返回 null 分不清「确认无
        // SONAME」与「文件正写一半/截断」，缓存 null 会把瞬时状态
        // 毒化成长期误判缺 SONAME；null 每次重读，成本可忽略。
        if (soname != null && !soname.isEmpty()) {
            synchronized (CACHE_META) {
                CACHE_META.put(key, meta);
                CACHE_VALUE.put(key, soname);
            }
        }
        return soname;
    }

    private static String cacheMeta(File file) {
        Object fileKey = null;
        try {
            fileKey = java.nio.file.Files.readAttributes(file.toPath(),
                    java.nio.file.attribute.BasicFileAttributes.class).fileKey();
        } catch (Exception ignored) {
            // 取不到 fileKey 时退回大小+mtime（仍比只按路径强）。
        }
        return fileKey + "|" + file.length() + "|" + file.lastModified();
    }

    private static String parse(File file) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            byte[] ident = new byte[16];
            raf.readFully(ident);
            if (ident[0] != 0x7F || ident[1] != 'E' || ident[2] != 'L' || ident[3] != 'F') {
                return null;
            }
            boolean is64 = ident[4] == 2;
            if (ident[5] != 1) return null; // 只处理小端（arm64/armv7 都是）
            long phoff;
            int phentsize;
            int phnum;
            if (is64) {
                phoff = readLongLE(raf, 32);
                phentsize = readShortLE(raf, 54);
                phnum = readShortLE(raf, 56);
            } else {
                phoff = readIntLE(raf, 28) & 0xFFFFFFFFL;
                phentsize = readShortLE(raf, 42);
                phnum = readShortLE(raf, 44);
            }
            long dynOffset = -1;
            long dynSize = 0;
            // PT_LOAD 段表（vaddr -> offset 换算用），段数很少直接数组存。
            long[] loadOffset = new long[phnum];
            long[] loadVaddr = new long[phnum];
            long[] loadFilesz = new long[phnum];
            int loadCount = 0;
            for (int i = 0; i < phnum; i++) {
                long off = phoff + (long) i * phentsize;
                long type;
                long pOffset;
                long pVaddr;
                long pFilesz;
                if (is64) {
                    type = readIntLE(raf, off) & 0xFFFFFFFFL;
                    pOffset = readLongLE(raf, off + 8);
                    pVaddr = readLongLE(raf, off + 16);
                    pFilesz = readLongLE(raf, off + 32);
                } else {
                    type = readIntLE(raf, off) & 0xFFFFFFFFL;
                    pOffset = readIntLE(raf, off + 4) & 0xFFFFFFFFL;
                    pVaddr = readIntLE(raf, off + 8) & 0xFFFFFFFFL;
                    pFilesz = readIntLE(raf, off + 16) & 0xFFFFFFFFL;
                }
                if (type == PT_LOAD) {
                    loadOffset[loadCount] = pOffset;
                    loadVaddr[loadCount] = pVaddr;
                    loadFilesz[loadCount] = pFilesz;
                    loadCount++;
                } else if (type == PT_DYNAMIC) {
                    dynOffset = pOffset;
                    dynSize = pFilesz;
                }
            }
            if (dynOffset < 0) return null;
            int entsz = is64 ? 16 : 8;
            long strtabVaddr = -1;
            long strsz = 0;
            long sonameIndex = -1;
            for (long pos = dynOffset; pos + entsz <= dynOffset + dynSize; pos += entsz) {
                long tag;
                long val;
                if (is64) {
                    tag = readLongLE(raf, pos);
                    val = readLongLE(raf, pos + 8);
                } else {
                    tag = readIntLE(raf, pos);
                    val = readIntLE(raf, pos + 4) & 0xFFFFFFFFL;
                }
                if (tag == DT_NULL) break;
                if (tag == DT_STRTAB) strtabVaddr = val;
                else if (tag == DT_STRSZ) strsz = val;
                else if (tag == DT_SONAME) sonameIndex = val;
            }
            if (sonameIndex < 0 || strtabVaddr < 0 || strsz <= 0 || sonameIndex >= strsz) {
                return null;
            }
            long strtabOffset = -1;
            for (int i = 0; i < loadCount; i++) {
                if (strtabVaddr >= loadVaddr[i] && strtabVaddr < loadVaddr[i] + loadFilesz[i]) {
                    strtabOffset = loadOffset[i] + (strtabVaddr - loadVaddr[i]);
                    break;
                }
            }
            if (strtabOffset < 0) return null;
            long maxLen = Math.min(strsz - sonameIndex, 256);
            byte[] buf = new byte[(int) maxLen];
            raf.seek(strtabOffset + sonameIndex);
            raf.readFully(buf);
            int end = 0;
            while (end < buf.length && buf[end] != 0) end++;
            if (end == 0) return null;
            return new String(buf, 0, end, StandardCharsets.UTF_8);
        }
    }

    private static int readShortLE(RandomAccessFile raf, long pos) throws IOException {
        raf.seek(pos);
        int b0 = raf.read();
        int b1 = raf.read();
        if (b0 < 0 || b1 < 0) throw new IOException("EOF");
        return b0 | (b1 << 8);
    }

    private static int readIntLE(RandomAccessFile raf, long pos) throws IOException {
        raf.seek(pos);
        byte[] b = new byte[4];
        raf.readFully(b);
        return (b[0] & 0xFF) | ((b[1] & 0xFF) << 8) | ((b[2] & 0xFF) << 16) | ((b[3] & 0xFF) << 24);
    }

    private static long readLongLE(RandomAccessFile raf, long pos) throws IOException {
        raf.seek(pos);
        byte[] b = new byte[8];
        raf.readFully(b);
        long v = 0;
        for (int i = 7; i >= 0; i--) v = (v << 8) | (b[i] & 0xFFL);
        return v;
    }
}
