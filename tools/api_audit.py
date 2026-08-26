# -*- coding: utf-8 -*-
"""
Android 低版本 API 兼容性字节码审查。

把 APK 的 classes.dex / app 的 classes.jar / 第三方 libs 里所有对系统类的方法引用，
逐条到指定低版本 android.jar 里查找（沿继承链 + 接口递归），
列出运行时会 NoSuchMethodError / NoClassDefFoundError 的调用。

用法:
  python api_audit.py --apk bin/App.apk        --jar .../android-10/android.jar
  python api_audit.py --appjar bin/classes.jar --jar .../android-10/android.jar
  python api_audit.py --libs libs              --jar .../android-10/android.jar

--appjar 结果必须为 0；--apk 减去 --appjar 的部分即第三方库，用 --libs 定位来源类后按
SKILL.md 的「判定第三方库命中是否真的危险」表判断。
"""
import argparse
import glob
import os
import struct
import sys
import zipfile

# ---------------- class 文件常量池 ----------------

CP_SKIP = {3: 4, 4: 4, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4, 12: 4,
           15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}


def read_cp(b):
    p = 8
    cpc = struct.unpack_from(">H", b, p)[0]
    p += 2
    cp = {}
    i = 1
    while i < cpc:
        tag = b[p]
        p += 1
        if tag == 1:
            ln = struct.unpack_from(">H", b, p)[0]
            p += 2
            cp[i] = ("utf8", b[p:p + ln].decode("utf-8", "replace"))
            p += ln
        elif tag in (5, 6):
            p += 8
            i += 1
        elif tag in (7, 8):
            cp[i] = ("idx1", struct.unpack_from(">H", b, p)[0])
            p += 2
        elif tag in (9, 10, 11, 12):
            a, c = struct.unpack_from(">HH", b, p)
            cp[i] = ("pair", tag, a, c)
            p += 4
        else:
            p += CP_SKIP.get(tag, 2)
        i += 1
    return cp, p


def _utf(cp, i):
    v = cp.get(i)
    return v[1] if v and v[0] == "utf8" else None


def _cls(cp, i):
    v = cp.get(i)
    return _utf(cp, v[1]) if v and v[0] == "idx1" else None


def parse_class(b):
    """-> (this, super, [interfaces], set((name, desc)))"""
    if b[:4] != b"\xca\xfe\xba\xbe":
        return None
    cp, p = read_cp(b)
    p += 2
    this = _cls(cp, struct.unpack_from(">H", b, p)[0]); p += 2
    si = struct.unpack_from(">H", b, p)[0]; p += 2
    sup = _cls(cp, si) if si else None
    nif = struct.unpack_from(">H", b, p)[0]; p += 2
    ifs = []
    for _ in range(nif):
        ifs.append(_cls(cp, struct.unpack_from(">H", b, p)[0]))
        p += 2

    def members():
        nonlocal p
        n = struct.unpack_from(">H", b, p)[0]; p += 2
        out = []
        for _ in range(n):
            p += 2
            nm = _utf(cp, struct.unpack_from(">H", b, p)[0]); p += 2
            ds = _utf(cp, struct.unpack_from(">H", b, p)[0]); p += 2
            na = struct.unpack_from(">H", b, p)[0]; p += 2
            for _a in range(na):
                p += 2
                ln = struct.unpack_from(">I", b, p)[0]; p += 4
                p += ln
            out.append((nm, ds))
        return out

    members()
    return this, sup, ifs, set(members())


def methodrefs(b):
    """-> ([(owner, name, desc)], this_class)  该 class 引用的所有方法"""
    if b[:4] != b"\xca\xfe\xba\xbe":
        return [], None
    cp, p = read_cp(b)
    p += 2
    this = _cls(cp, struct.unpack_from(">H", b, p)[0])
    out = []
    for v in cp.values():
        if v[0] == "pair" and v[1] in (10, 11):
            owner = _cls(cp, v[2])
            nt = cp.get(v[3])
            if owner and nt and nt[0] == "pair":
                out.append((owner, _utf(cp, nt[2]), _utf(cp, nt[3])))
    return out, this


# ---------------- dex 解析 ----------------

def _uleb(buf, off):
    r = s = 0
    while True:
        b = buf[off]; off += 1
        r |= (b & 0x7F) << s
        if not (b & 0x80):
            return r, off
        s += 7


def parse_dex(d):
    """-> [(class_desc, name, proto_desc)]  dex 的 method_ids 表"""
    string_n, string_o = struct.unpack_from("<II", d, 56)
    type_n, type_o = struct.unpack_from("<II", d, 64)
    proto_n, proto_o = struct.unpack_from("<II", d, 72)
    meth_n, meth_o = struct.unpack_from("<II", d, 88)

    strings = []
    for i in range(string_n):
        off = struct.unpack_from("<I", d, string_o + i * 4)[0]
        _, off = _uleb(d, off)
        strings.append(d[off:d.index(b"\x00", off)].decode("utf-8", "replace"))

    types = [strings[struct.unpack_from("<I", d, type_o + i * 4)[0]] for i in range(type_n)]

    protos = []
    for i in range(proto_n):
        _sh, ret, poff = struct.unpack_from("<III", d, proto_o + i * 12)
        params = []
        if poff:
            n = struct.unpack_from("<I", d, poff)[0]
            for k in range(n):
                params.append(types[struct.unpack_from("<H", d, poff + 4 + k * 2)[0]])
        protos.append("(" + "".join(params) + ")" + types[ret])

    out = []
    for i in range(meth_n):
        c, pr, nm = struct.unpack_from("<HHI", d, meth_o + i * 8)
        out.append((types[c], strings[nm], protos[pr]))
    return out


# ---------------- 查找 ----------------

SYS = ("android/", "java/", "javax/", "org/apache/", "org/json/",
       "org/w3c/", "org/xml/", "dalvik/", "junit/")


def load_platform(jar):
    db = {}
    with zipfile.ZipFile(jar) as z:
        for n in z.namelist():
            if not n.endswith(".class"):
                continue
            try:
                r = parse_class(z.read(n))
            except Exception:
                continue
            if r and r[0]:
                db[r[0]] = (r[1], r[2], r[3])
    return db


def has(db, cls, name, desc, depth=0):
    """True=有  False=类在但方法没有  None=类整个不存在"""
    if depth > 40 or cls not in db:
        return None
    sup, ifs, ms = db[cls]
    if (name, desc) in ms:
        return True
    for par in ([sup] if sup else []) + list(ifs or []):
        if par and par in db and has(db, par, name, desc, depth + 1) is True:
            return True
    return False


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--jar", required=True, help="低版本 android.jar，如 platforms/android-10/android.jar")
    ap.add_argument("--apk", help="APK，审查其 classes.dex（含第三方库）")
    ap.add_argument("--appjar", help="app 自身 classes.jar，结果应为 0")
    ap.add_argument("--libs", help="第三方 jar 目录，按库定位来源类")
    a = ap.parse_args()

    print("解析平台 %s ..." % os.path.basename(a.jar))
    db = load_platform(a.jar)
    print("  平台类总数: %d\n" % len(db))

    if a.apk:
        with zipfile.ZipFile(a.apk) as z:
            dex = z.read("classes.dex")
        ms = parse_dex(dex)
        print("[APK] %s  方法引用 %d 条" % (os.path.basename(a.apk), len(ms)))
        bad_c, bad_m, seen = [], [], set()
        for cls, nm, ds in ms:
            if not cls.startswith("L"):
                continue
            c = cls[1:-1]
            if not c.startswith(SYS) or (c, nm, ds) in seen:
                continue
            seen.add((c, nm, ds))
            r = has(db, c, nm, ds)
            if r is None:
                bad_c.append((c, nm))
            elif r is False:
                bad_m.append((c, nm, ds))
        _report(bad_c, bad_m)

    if a.appjar:
        print("[APP] %s" % os.path.basename(a.appjar))
        bad_c, bad_m, n = [], [], 0
        with zipfile.ZipFile(a.appjar) as z:
            for e in z.namelist():
                if not e.endswith(".class"):
                    continue
                n += 1
                refs, this = methodrefs(z.read(e))
                for o, nm, ds in refs:
                    if not o.startswith(SYS):
                        continue
                    r = has(db, o, nm, ds)
                    if r is None:
                        bad_c.append((o, "%s  <- %s" % (nm, this)))
                    elif r is False:
                        bad_m.append((o, nm, "%s   <- %s" % (ds, this)))
        print("  扫描类: %d" % n)
        _report(bad_c, bad_m)

    if a.libs:
        for jar in sorted(glob.glob(os.path.join(a.libs, "*.jar"))):
            hits = {}
            with zipfile.ZipFile(jar) as z:
                for e in z.namelist():
                    if not e.endswith(".class"):
                        continue
                    refs, this = methodrefs(z.read(e))
                    for o, nm, ds in refs:
                        if o.startswith(SYS) and has(db, o, nm, ds) is not True:
                            hits.setdefault(this, set()).add(o.split("/")[-1] + "." + str(nm))
            if hits:
                print("### %s" % os.path.basename(jar))
                for k in sorted(hits):
                    print("   %-50s %s" % (k.split("/")[-1], ", ".join(sorted(hits[k]))[:70]))
                print("")


def _report(bad_c, bad_m):
    print("  " + "-" * 62)
    if bad_c:
        print("  [X] 类不存在 (NoClassDefFoundError) %d 条:" % len(bad_c))
        for c, n in bad_c:
            print("      %s . %s" % (c, n))
    else:
        print("  [OK] 引用的系统类  全部存在")
    if bad_m:
        print("  [X] 方法不存在 (NoSuchMethodError) %d 条:" % len(bad_m))
        for c, n, d in sorted(bad_m):
            print("      %s.%s%s" % (c, n, d))
    else:
        print("  [OK] 调用的系统方法  全部存在")
    print("  " + "-" * 62 + "\n")


if __name__ == "__main__":
    main()
