#!/usr/bin/env python3
"""给缺 DT_SONAME 的 ELF 共享库补 SONAME（原地改写，追加一个 PT_LOAD 段）。

注：已废弃。2026-12-21 晚同步上游后，打包改走 patchelf 全模块库检查
（app/build.gradle ensureModuleLibSoname：严格 ELF 解析确认无
DT_SONAME 才补、读失败中止打包、已有 SONAME 不动，python_ext 只查
四件预载库），本脚本不再被构建调用，保留作无 patchelf 环境的手工
工具。手工使用注意：已有不同 SONAME 时本脚本报错退出不改写；
不要用它批量改模块库（MPV libmv*/libmw* 靠原 SONAME）。

背景：Chaquopy 的 libpython3.10.so 没有 DT_SONAME。在 APK 内时依赖方
（libchaquopy_java.so、bootstrap/stdlib 扩展）靠 linker 在 nativeLibraryDir
按文件名找到它；拆成可选模块后库在 app 私有模块目录，不在 linker 搜索
路径里，预载 System.load(绝对路径) 后依赖方按 DT_NEEDED 名字查已载入
库时因无 SONAME 匹配不上，报
  dlopen failed: library "libpython3.10.so" not found
补上 SONAME 后预载即按名字登记，依赖解析恢复。

做法（不依赖 patchelf，ELF32/64 小端）：
  文件尾追加一页对齐的新段，内含 .dynamic 副本 + .dynstr 副本（尾部
  追加 SONAME 字符串）；副本里 DT_STRTAB/DT_STRSZ 指向新 dynstr，
  借 DT_FLAGS_1 的槽位改 DT_SONAME（FLAGS_1 只有 NOW 位，与
  DT_FLAGS 的 BIND_NOW 重复，去掉无碍）；PT_DYNAMIC 改指新 dynamic；
  PT_GNU_STACK 程序头改作新段的 PT_LOAD（RW；缺 GNU_STACK 时 linker
  默认非执行栈，与原 RW 标记一致）。
已带正确 SONAME 时不改文件（幂等）。校验不过直接报错退出，不写坏文件。
"""
import struct
import sys

PT_LOAD = 1
PT_DYNAMIC = 2
PT_GNU_STACK = 0x6474E551
DT_NULL = 0
DT_NEEDED = 1
DT_STRSZ = 10
DT_STRTAB = 5
DT_SONAME = 14
DT_FLAGS_1 = 0x6FFFFFFB
PAGE = 0x4000  # Android 15+ 16K 页；段对齐取 16K 两边都兼容


def align_up(value, align):
    return (value + align - 1) // align * align


class Elf:
    def __init__(self, data):
        if data[:4] != b"\x7fELF":
            raise ValueError("不是 ELF 文件")
        self.data = bytearray(data)
        self.is64 = data[4] == 2
        if data[5] != 1:
            raise ValueError("只支持小端 ELF")
        en = "<"
        self.en = en
        if self.is64:
            self.e_phoff = struct.unpack_from(en + "Q", data, 32)[0]
            self.e_phentsize, self.e_phnum = struct.unpack_from(en + "HH", data, 54)
        else:
            self.e_phoff = struct.unpack_from(en + "I", data, 28)[0]
            self.e_phentsize, self.e_phnum = struct.unpack_from(en + "HH", data, 42)
        self.phdrs = []  # (index, type, offset, vaddr, filesz, memsz, flags, align)
        for i in range(self.e_phnum):
            off = self.e_phoff + i * self.e_phentsize
            if self.is64:
                p_type, p_flags = struct.unpack_from(en + "II", data, off)
                p_offset, p_vaddr, _paddr, p_filesz, p_memsz, p_align = struct.unpack_from(
                    en + "QQQQQQ", data, off + 8)
            else:
                p_type, p_offset, p_vaddr, _paddr, p_filesz, p_memsz, p_flags, p_align = \
                    struct.unpack_from(en + "IIIIIIII", data, off)
            self.phdrs.append([i, p_type, p_offset, p_vaddr, p_filesz, p_memsz, p_flags, p_align])

    def write_phdr(self, ph):
        i, p_type, p_offset, p_vaddr, p_filesz, p_memsz, p_flags, p_align = ph
        off = self.e_phoff + i * self.e_phentsize
        en = self.en
        if self.is64:
            struct.pack_into(en + "II", self.data, off, p_type, p_flags)
            struct.pack_into(en + "QQQQQQ", self.data, off + 8,
                             p_offset, p_vaddr, p_vaddr, p_filesz, p_memsz, p_align)
        else:
            struct.pack_into(en + "IIIIIIII", self.data, off,
                             p_type, p_offset, p_vaddr, p_vaddr,
                             p_filesz, p_memsz, p_flags, p_align)

    def vaddr_to_offset(self, vaddr):
        for _i, p_type, p_offset, p_vaddr, p_filesz, _m, _f, _a in self.phdrs:
            if p_type == PT_LOAD and p_vaddr <= vaddr < p_vaddr + p_filesz:
                return p_offset + (vaddr - p_vaddr)
        raise ValueError(f"虚拟地址 {vaddr:#x} 不在任何 PT_LOAD 文件范围内")

    def dynamic_entries(self):
        for ph in self.phdrs:
            if ph[1] == PT_DYNAMIC:
                self.dyn_phdr = ph
                break
        else:
            raise ValueError("没有 PT_DYNAMIC")
        off, size = self.dyn_phdr[2], self.dyn_phdr[4]
        entsz = 16 if self.is64 else 8
        entries = []
        for i in range(size // entsz):
            if self.is64:
                tag, val = struct.unpack_from(self.en + "qQ", self.data, off + i * entsz)
            else:
                tag, val = struct.unpack_from(self.en + "iI", self.data, off + i * entsz)
            entries.append([tag, val])
            if tag == DT_NULL:
                break
        return entries

    def dynstr(self, entries):
        strtab = strsz = None
        for tag, val in entries:
            if tag == DT_STRTAB:
                strtab = val
            elif tag == DT_STRSZ:
                strsz = val
        if strtab is None or strsz is None:
            raise ValueError("dynamic 缺 DT_STRTAB/DT_STRSZ")
        off = self.vaddr_to_offset(strtab)
        return bytes(self.data[off:off + strsz]), strtab, strsz


def patch(data, soname):
    """返回 (新字节, 是否改动)。已有正确 SONAME 时原样返回。"""
    elf = Elf(data)
    entries = elf.dynamic_entries()
    dynstr, _strtab_vaddr, strsz = elf.dynstr(entries)

    def dyn_string(idx):
        end = dynstr.index(b"\0", idx)
        return dynstr[idx:end].decode()

    for tag, val in entries:
        if tag == DT_SONAME:
            if dyn_string(val) == soname:
                return bytes(data), False
            raise ValueError(f"已有不同 SONAME: {dyn_string(val)}")

    flags1 = [e for e in entries if e[0] == DT_FLAGS_1]
    if not flags1:
        raise ValueError("没有可借位的 DT_FLAGS_1 条目")
    gnu_stack = [ph for ph in elf.phdrs if ph[1] == PT_GNU_STACK]
    if not gnu_stack:
        raise ValueError("没有可借位的 PT_GNU_STACK 程序头")

    # 新段布局：dynamic 副本在前，dynstr 副本（+SONAME 字符串）在后。
    entsz = 16 if elf.is64 else 8
    dyn_size = len(entries) * entsz
    new_dynstr = dynstr + soname.encode() + b"\0"
    content_size = dyn_size + len(new_dynstr)

    append_offset = align_up(len(data), PAGE)
    max_vaddr_end = max(ph[3] + ph[5] for ph in elf.phdrs if ph[1] == PT_LOAD)
    append_vaddr = align_up(max_vaddr_end, PAGE)
    # PT_LOAD 要求 p_vaddr ≡ p_offset (mod p_align)；两者都 PAGE 对齐即满足。

    new_entries = [list(e) for e in entries]
    for e in new_entries:
        if e[0] == DT_STRTAB:
            e[1] = append_vaddr + dyn_size
        elif e[0] == DT_STRSZ:
            e[1] = len(new_dynstr)
        elif e[0] == DT_FLAGS_1:
            e[0] = DT_SONAME
            e[1] = strsz  # SONAME 字符串在新 dynstr 的尾部偏移

    out = bytearray(data)
    out.extend(b"\0" * (append_offset - len(out)))
    for tag, val in new_entries:
        if elf.is64:
            out.extend(struct.pack(elf.en + "qQ", tag, val))
        else:
            out.extend(struct.pack(elf.en + "iI", tag, val))
    out.extend(new_dynstr)
    assert len(out) == append_offset + content_size

    elf.data = out
    # PT_DYNAMIC 改指新 dynamic。
    dyn_ph = list(elf.dyn_phdr)
    dyn_ph[2] = append_offset
    dyn_ph[3] = append_vaddr
    dyn_ph[4] = dyn_size
    dyn_ph[5] = dyn_size
    elf.write_phdr(dyn_ph)
    # PT_GNU_STACK 改作新段 PT_LOAD（RW，dynamic/dynstr 可写与原 RELRO 行为一致）。
    load_ph = list(gnu_stack[0])
    load_ph[1] = PT_LOAD
    load_ph[2] = append_offset
    load_ph[3] = append_vaddr
    load_ph[4] = content_size
    load_ph[5] = content_size
    load_ph[6] = 6  # PF_R | PF_W
    load_ph[7] = PAGE
    elf.write_phdr(load_ph)
    return bytes(elf.data), True


def main(argv):
    if len(argv) != 3:
        print("用法: patch_elf_soname.py <file.so> <soname>", file=sys.stderr)
        return 2
    path, soname = argv[1], argv[2]
    with open(path, "rb") as f:
        data = f.read()
    try:
        new_data, changed = patch(data, soname)
    except ValueError as e:
        print(f"patch_elf_soname: {path}: {e}", file=sys.stderr)
        return 1
    if changed:
        with open(path, "wb") as f:
            f.write(new_data)
        print(f"patch_elf_soname: {path}: 已补 SONAME {soname}（{len(data)} -> {len(new_data)} 字节）")
    else:
        print(f"patch_elf_soname: {path}: 已有 SONAME {soname}，不改")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
