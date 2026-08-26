# -*- coding: utf-8 -*-
"""
检查 native .so 能否在老 Android（bionic）上加载。
纯 Python 解析 ELF32，列出 DT_NEEDED 依赖 + 未定义的外部符号。
Android 2.3 的 libc/libdl 符号很少，用了新符号会 UnsatisfiedLinkError。
"""
import struct
import sys

path = sys.argv[1] if len(sys.argv) > 1 else r"lib\armeabi-v7a\libconscrypt_jni.so"
d = open(path, "rb").read()

assert d[:4] == b"\x7fELF", "不是 ELF"
is64 = d[4] == 2
print("文件: %s  (%.2f MB)  ELF%d" % (path, len(d) / 1048576.0, 64 if is64 else 32))

e_machine = struct.unpack_from("<H", d, 18)[0]
MACH = {40: "ARM (armeabi/v7a)", 183: "AARCH64", 3: "x86", 62: "x86_64"}
print("架构: %s" % MACH.get(e_machine, "unknown %d" % e_machine))

e_phoff = struct.unpack_from("<I", d, 28)[0]
e_phentsize = struct.unpack_from("<H", d, 42)[0]
e_phnum = struct.unpack_from("<H", d, 44)[0]

dyn_off = dyn_size = 0
loads = []
for i in range(e_phnum):
    o = e_phoff + i * e_phentsize
    p_type, p_offset, p_vaddr, p_paddr, p_filesz, p_memsz = struct.unpack_from("<IIIIII", d, o)
    if p_type == 2:
        dyn_off, dyn_size = p_offset, p_filesz
    elif p_type == 1:
        loads.append((p_vaddr, p_offset, p_filesz))

def v2o(vaddr):
    for va, off, sz in loads:
        if va <= vaddr < va + sz:
            return off + (vaddr - va)
    return None

DT = {}
DT_NEEDED = []
p = dyn_off
while p < dyn_off + dyn_size:
    tag, val = struct.unpack_from("<iI", d, p)
    p += 8
    if tag == 0:
        break
    if tag == 1:
        DT_NEEDED.append(val)
    else:
        DT[tag] = val

strtab = v2o(DT.get(5, 0))
strsz = DT.get(10, 0)

def s(off):
    o = strtab + off
    return d[o:d.index(b"\x00", o)].decode("utf-8", "replace")

print("\n=== DT_NEEDED 依赖库 ===")
for n in DT_NEEDED:
    print("  %s" % s(n))

soname = DT.get(14)
if soname is not None:
    print("SONAME: %s" % s(soname))

symtab = v2o(DT.get(6, 0))
syment = DT.get(11, 16)

hash_off = v2o(DT.get(4, 0)) if 4 in DT else None
nsym = 0
if hash_off:
    nbucket, nchain = struct.unpack_from("<II", d, hash_off)
    nsym = nchain
elif 0x6ffffef5 in DT:
    gh = v2o(DT[0x6ffffef5])
    nbuck, symndx, maskwords, shift2 = struct.unpack_from("<IIII", d, gh)
    b0 = gh + 16 + maskwords * 4
    mx = 0
    for i in range(nbuck):
        v = struct.unpack_from("<I", d, b0 + i * 4)[0]
        if v > mx:
            mx = v
    c = b0 + nbuck * 4
    i = mx - symndx
    while True:
        v = struct.unpack_from("<I", d, c + i * 4)[0]
        i += 1
        if v & 1:
            break
    nsym = symndx + i

undef = []
defined = 0
for i in range(nsym):
    o = symtab + i * syment
    st_name, st_value, st_size, st_info, st_other, st_shndx = struct.unpack_from("<IIIBBH", d, o)
    nm = s(st_name) if st_name else ""
    if not nm:
        continue
    if st_shndx == 0:
        undef.append(nm)
    else:
        defined += 1

print("\n=== 符号统计 ===")
print("  动态符号总数: %d   已定义: %d   未定义(需外部提供): %d" % (nsym, defined, len(undef)))

# Android 2.3 (API 9/10) bionic 里没有的常见符号
RISKY = {
    "__aeabi_memclr", "__aeabi_memclr4", "__aeabi_memclr8",
    "__aeabi_memcpy", "__aeabi_memcpy4", "__aeabi_memcpy8",
    "__aeabi_memmove", "__aeabi_memmove4", "__aeabi_memmove8",
    "__aeabi_memset", "__aeabi_memset4", "__aeabi_memset8",
    "android_dlopen_ext", "__system_property_read_callback",
    "getauxval", "pthread_rwlock_init", "pthread_rwlock_rdlock",
    "pthread_rwlock_wrlock", "pthread_rwlock_unlock", "pthread_rwlock_destroy",
    "pthread_condattr_setclock", "pthread_setname_np", "pthread_getattr_np",
    "posix_memalign", "mkostemp", "signalfd", "eventfd", "timerfd_create",
    "epoll_create1", "pipe2", "dup3", "accept4", "prlimit64",
    "__cxa_thread_atexit_impl", "atomic_thread_fence",
    "strtoll_l", "strtoull_l", "wcstold_l", "arc4random_buf",
    "clock_gettime", "gettid", "tgkill",
    "stpcpy", "stpncpy", "strchrnul", "memrchr", "mempcpy",
    "__gnu_Unwind_Find_exidx", "dl_iterate_phdr", "_Unwind_Backtrace",
    "sigaltstack", "swapcontext", "getcontext", "makecontext",
}
hit = sorted(set(undef) & RISKY)
print("\n=== Android 2.3 高风险符号 ===")
if hit:
    for h in hit:
        print("  [!] %s" % h)
else:
    print("  未命中已知高风险符号")

print("\n=== 全部外部符号（按库归类前 60 个） ===")
for nm in sorted(set(undef))[:60]:
    print("  %s" % nm)
if len(set(undef)) > 60:
    print("  ... 共 %d 个" % len(set(undef)))
