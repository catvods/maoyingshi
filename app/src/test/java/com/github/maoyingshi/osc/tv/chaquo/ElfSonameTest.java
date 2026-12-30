package com.github.maoyingshi.osc.tv.chaquo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * libpython3.10.so 缺 DT_SONAME 是 .py 源全空的真机根因（模块目录不在
 * linker 搜索路径，预载后依赖方按 DT_NEEDED 名字查不到它）。
 * 本测试锁住 ElfSoname 能区分「有 SONAME / 无 SONAME」，供
 * ModuleManager 把旧 Python 模块判损坏提示重新下载。
 */
public class ElfSonameTest {

    @Test
    public void readsSonameWhenPresent() throws Exception {
        File file = writeElf("libpython3.10.so");
        assertEquals("libpython3.10.so", ElfSoname.read(file));
    }

    @Test
    public void returnsNullWhenSonameMissing() throws Exception {
        File file = writeElf(null);
        assertNull(ElfSoname.read(file));
    }

    @Test
    public void replacedFileSameSizeAndMtimeIsReRead() throws Exception {
        // 重装换位后新文件与旧文件同大小、同 mtime：缓存键带 fileKey，
        // 不能把旧「无 SONAME」结论套到新文件上（装好又判损坏）。
        File good = writeElf("libpython3.10.so");
        byte[] goodBytes = Files.readAllBytes(good.toPath());
        File file = writeElf(null);
        // 无 SONAME 版尾部补零到与有 SONAME 版同大小（解析忽略尾部）。
        byte[] padded = java.util.Arrays.copyOf(
                Files.readAllBytes(file.toPath()), goodBytes.length);
        Files.write(file.toPath(), padded);
        assertNull(ElfSoname.read(file));
        long modified = file.lastModified();
        File replacement = new File(file.getParentFile(),
                file.getName() + ".new");
        Files.write(replacement.toPath(), goodBytes);
        Files.move(replacement.toPath(), file.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        assertTrue(file.setLastModified(modified));
        assertEquals("libpython3.10.so", ElfSoname.read(file));
    }

    @Test
    public void returnsNullForNonElf() throws Exception {
        File file = File.createTempFile("notelf", ".so");
        Files.write(file.toPath(), "hello".getBytes(StandardCharsets.UTF_8));
        assertNull(ElfSoname.read(file));
    }

    /** 合成最小 ELF64 小端：一个 PT_LOAD 覆盖全文件 + PT_DYNAMIC。 */
    private static File writeElf(String soname) throws Exception {
        byte[] dynstr = ("\0libc.so\0" + (soname == null ? "" : soname + "\0"))
                .getBytes(StandardCharsets.UTF_8);
        int ehsize = 64;
        int phentsize = 56;
        int phnum = 2;
        int dynOffset = ehsize + phentsize * phnum;
        int dynEntries = soname == null ? 4 : 5; // NEEDED, STRTAB, STRSZ, [SONAME], NULL
        int dynSize = dynEntries * 16;
        int dynstrOffset = dynOffset + dynSize;
        int total = dynstrOffset + dynstr.length;

        ByteBuffer buf = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(0, (byte) 0x7F).put(1, (byte) 'E').put(2, (byte) 'L').put(3, (byte) 'F');
        buf.put(4, (byte) 2); // ELFCLASS64
        buf.put(5, (byte) 1); // little endian
        buf.putLong(32, ehsize); // e_phoff
        buf.putShort(54, (short) phentsize);
        buf.putShort(56, (short) phnum);

        // PT_LOAD 全文件
        int ph = ehsize;
        buf.putInt(ph, 1);
        buf.putInt(ph + 4, 5);
        buf.putLong(ph + 8, 0);
        buf.putLong(ph + 16, 0);
        buf.putLong(ph + 24, 0);
        buf.putLong(ph + 32, total);
        buf.putLong(ph + 40, total);
        buf.putLong(ph + 48, 0x1000);
        // PT_DYNAMIC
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
        pos = putDyn(buf, pos, 1, 1); // DT_NEEDED libc.so
        pos = putDyn(buf, pos, 5, dynstrOffset); // DT_STRTAB (vaddr == offset)
        pos = putDyn(buf, pos, 10, dynstr.length); // DT_STRSZ
        if (soname != null) pos = putDyn(buf, pos, 14, 9); // DT_SONAME
        putDyn(buf, pos, 0, 0); // DT_NULL

        buf.position(dynstrOffset);
        buf.put(dynstr);

        File file = File.createTempFile("elfsoname", ".so");
        Files.write(file.toPath(), buf.array());
        return file;
    }

    private static int putDyn(ByteBuffer buf, int pos, long tag, long val) {
        buf.putLong(pos, tag);
        buf.putLong(pos + 8, val);
        return pos + 16;
    }
}
