#!/usr/bin/env python3
"""按目标平台裁剪 Lite 后端 fat jar，减小安装包体积且不改变本平台功能。

裁剪内容：
  1. BOOT-INF/classes/lite/python/sma_autoui-*.whl：只保留目标平台匹配的 wheel
     （PythonRuntimeInstaller.wheelScore 只会选中本平台 wheel，其它平台 wheel 运行期不会加载）；
  2. BOOT-INF/lib/sqlite-jdbc-*.jar：只保留目标平台的原生 SQLite 库；
  3. BOOT-INF/lib/jna-*.jar：只保留目标平台的 jnidispatch 原生库。

用法：
  python3 scripts/trim-lite-backend.py --platform linux --arch x64 \\
      --jar backend/admin/target/callfans-standard.jar --out dist/.../callfans-lite.jar --require-wheel
"""
import argparse
import copy
import io
import os
import re
import sys
import time
import zipfile

# Windows 控制台默认代码页可能无法编码中文日志
for _stream in (sys.stdout, sys.stderr):
    try:
        _stream.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

WHEEL_PREFIX = "BOOT-INF/classes/lite/python/"

SQLITE_DIRS = {
    ("win", "x64"): ("org/sqlite/native/Windows/x86_64",),
    ("win", "arm64"): ("org/sqlite/native/Windows/aarch64",),
    ("mac", "arm64"): ("org/sqlite/native/Mac/aarch64",),
    ("mac", "x64"): ("org/sqlite/native/Mac/x86_64",),
    ("linux", "x64"): (
        "org/sqlite/native/Linux/x86_64",
        "org/sqlite/native/Linux-Musl/x86_64",
    ),
    ("linux", "arm64"): (
        "org/sqlite/native/Linux/aarch64",
        "org/sqlite/native/Linux-Musl/aarch64",
    ),
}

JNA_NATIVE = {
    ("win", "x64"): "com/sun/jna/win32-x86-64/jnidispatch.dll",
    ("win", "arm64"): "com/sun/jna/win32-aarch64/jnidispatch.dll",
    ("mac", "arm64"): "com/sun/jna/darwin-aarch64/libjnidispatch.jnilib",
    ("mac", "x64"): "com/sun/jna/darwin-x86-64/libjnidispatch.jnilib",
    ("linux", "x64"): "com/sun/jna/linux-x86-64/libjnidispatch.so",
    ("linux", "arm64"): "com/sun/jna/linux-aarch64/libjnidispatch.so",
}

SNAPPY_NATIVE = {
    ("win", "x64"): "org/xerial/snappy/native/Windows/x86_64/snappyjava.dll",
    ("win", "arm64"): "org/xerial/snappy/native/Windows/aarch64/snappyjava.dll",
    ("mac", "arm64"): "org/xerial/snappy/native/Mac/aarch64/libsnappyjava.dylib",
    ("mac", "x64"): "org/xerial/snappy/native/Mac/x86_64/libsnappyjava.dylib",
    ("linux", "x64"): "org/xerial/snappy/native/Linux/x86_64/libsnappyjava.so",
    ("linux", "arm64"): "org/xerial/snappy/native/Linux/aarch64/libsnappyjava.so",
}

# Lite 桌面版用本机定时器（LocalJobScheduler），不启动 XXL-JOB 执行器，不加载 Groovy GLUE；
# MySQL Connector 仅 X DevAPI 引用 protobuf，JDBC 连接不走该路径。两者仅用于对应标准服务端模式。
DROP_JARS = [
    re.compile(r"^BOOT-INF/lib/groovy-[0-9].*\.jar$"),
    re.compile(r"^BOOT-INF/lib/protobuf-java-[0-9].*\.jar$"),
]


def wheel_matches(name: str, platform: str, arch: str) -> bool:
    lower = name.lower()
    if not lower.endswith(".whl"):
        return False
    if lower.endswith("-py3-none-any.whl"):
        return True
    if "-cp312-" not in lower:
        return False
    if platform == "win":
        tag = "win_amd64" if arch == "x64" else "win_arm64"
        return lower.endswith("-" + tag + ".whl")
    if platform == "mac":
        if "-macosx_" not in lower:
            return False
        if lower.endswith("_universal2.whl"):
            return True
        tag = "arm64" if arch == "arm64" else "x86_64"
        return lower.endswith("_" + tag + ".whl")
    if platform == "linux":
        if arch == "x64":
            return lower.endswith("linux_x86_64.whl") or (
                "manylinux" in lower and lower.endswith("_x86_64.whl")
            )
        return lower.endswith("linux_aarch64.whl") or (
            "manylinux" in lower and lower.endswith("_aarch64.whl")
        )
    return False


def rewrite_inner_jar(data: bytes, keep_fn, stats: dict) -> bytes:
    zin = zipfile.ZipFile(io.BytesIO(data))
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w") as zout:
        for info in zin.infolist():
            if not keep_fn(info.filename):
                stats["dropped_files"] += 1
                stats["dropped_bytes"] += info.compress_size
                continue
            stats["kept_files"] += 1
            entry = copy.copy(info)
            entry.header_offset = 0
            zout.writestr(entry, zin.read(info.filename))
    return out.getvalue()


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--platform", required=True, choices=["linux", "mac", "win"])
    ap.add_argument("--arch", required=True, choices=["x64", "arm64"])
    ap.add_argument("--jar", required=True, help="原始 callfans-standard.jar")
    ap.add_argument("--out", required=True, help="裁剪后的 jar 输出路径")
    ap.add_argument(
        "--require-wheel",
        action="store_true",
        help="目标平台没有内置 sma_autoui wheel 时直接失败（CI/正式打包必须开启）",
    )
    args = ap.parse_args()

    key = (args.platform, args.arch)
    if key not in SQLITE_DIRS:
        print("不支持的平台/架构：%s/%s" % key, file=sys.stderr)
        return 2

    sqlite_re = re.compile(r"^BOOT-INF/lib/sqlite-jdbc-.*\.jar$")
    jna_re = re.compile(r"^BOOT-INF/lib/jna-[0-9].*\.jar$")
    snappy_re = re.compile(r"^BOOT-INF/lib/snappy-java-[0-9].*\.jar$")
    sqlite_dirs = SQLITE_DIRS[key]
    jna_native = JNA_NATIVE[key]
    snappy_native = SNAPPY_NATIVE[key]

    def keep_sqlite(fn: str) -> bool:
        if "/native/" in fn:
            return any(fn.startswith(d + "/") for d in sqlite_dirs)
        return True

    def keep_jna(fn: str) -> bool:
        base = fn.rsplit("/", 1)[-1]
        if fn.startswith("com/sun/jna/") and base.startswith(("libjnidispatch", "jnidispatch")):
            return fn == jna_native
        return True

    def keep_snappy(fn: str) -> bool:
        if fn.startswith("org/xerial/snappy/native/"):
            base = fn.rsplit("/", 1)[-1]
            if base.endswith((".so", ".dll", ".dylib", ".jnilib", ".a")):
                return fn == snappy_native
        return True

    t0 = time.time()
    src_size = os.path.getsize(args.jar)
    skipped_wheels = []
    kept_wheels = []
    dropped_jars = []
    seen_sqlite = False
    seen_jna = False
    sqlite_native_kept = 0
    jna_native_kept = 0

    out_dir = os.path.dirname(os.path.abspath(args.out))
    if out_dir:
        os.makedirs(out_dir, exist_ok=True)
    tmp_out = args.out + ".tmp"

    try:
        with zipfile.ZipFile(args.jar) as zin, zipfile.ZipFile(tmp_out, "w") as zout:
            for info in zin.infolist():
                name = info.filename
                if name.startswith(WHEEL_PREFIX) and name.lower().endswith(".whl"):
                    if wheel_matches(name, args.platform, args.arch):
                        kept_wheels.append(name)
                    else:
                        skipped_wheels.append(name)
                        continue
                if any(rx.match(name) for rx in DROP_JARS):
                    dropped_jars.append(name)
                    continue
                data = None
                if sqlite_re.match(name):
                    seen_sqlite = True
                    stats = {"kept_files": 0, "dropped_files": 0, "dropped_bytes": 0}
                    data = rewrite_inner_jar(zin.read(name), keep_sqlite, stats)
                    inner_names = zipfile.ZipFile(io.BytesIO(data)).namelist()
                    sqlite_native_kept = sum(
                        1
                        for n in inner_names
                        if "/native/" in n and any(n.startswith(d + "/") for d in sqlite_dirs)
                    )
                    print(
                        "  sqlite-jdbc: 保留条目 %d，剔除 %d（约 %.1f MB）"
                        % (stats["kept_files"], stats["dropped_files"], stats["dropped_bytes"] / 1e6)
                    )
                elif jna_re.match(name):
                    seen_jna = True
                    stats = {"kept_files": 0, "dropped_files": 0, "dropped_bytes": 0}
                    data = rewrite_inner_jar(zin.read(name), keep_jna, stats)
                    inner_names = zipfile.ZipFile(io.BytesIO(data)).namelist()
                    jna_native_kept = sum(1 for n in inner_names if n == jna_native)
                    print(
                        "  jna: 保留条目 %d，剔除 %d（约 %.1f MB）"
                        % (stats["kept_files"], stats["dropped_files"], stats["dropped_bytes"] / 1e6)
                    )
                elif snappy_re.match(name):
                    stats = {"kept_files": 0, "dropped_files": 0, "dropped_bytes": 0}
                    data = rewrite_inner_jar(zin.read(name), keep_snappy, stats)
                    print(
                        "  snappy-java: 保留条目 %d，剔除 %d（约 %.1f MB）"
                        % (stats["kept_files"], stats["dropped_files"], stats["dropped_bytes"] / 1e6)
                    )
                entry = copy.copy(info)
                entry.header_offset = 0
                if data is None:
                    zout.writestr(entry, zin.read(name))
                else:
                    zout.writestr(entry, data)

        specific_wheels = [w for w in kept_wheels if not w.lower().endswith("-py3-none-any.whl")]
        if not seen_sqlite or sqlite_native_kept <= 0:
            raise RuntimeError("裁剪后的 jar 缺少 sqlite-jdbc 或目标平台 SQLite 原生库")
        if not seen_jna or jna_native_kept <= 0:
            raise RuntimeError("裁剪后的 jar 缺少 jna 或目标平台 jnidispatch 原生库")
        if args.require_wheel and not specific_wheels:
            raise RuntimeError(
                "jar 中没有匹配 %s/%s 的内置 sma_autoui wheel（现有：%s）"
                % (args.platform, args.arch, ", ".join(os.path.basename(x) for x in skipped_wheels) or "无")
            )

        # 输出 zip 完整性自检
        with zipfile.ZipFile(tmp_out) as check:
            bad = check.testzip()
            if bad is not None:
                raise RuntimeError("裁剪后的 jar 校验失败：" + bad)
            for name in check.namelist():
                if sqlite_re.match(name):
                    inner = zipfile.ZipFile(io.BytesIO(check.read(name)))
                    if inner.testzip() is not None:
                        raise RuntimeError("裁剪后的 sqlite-jdbc 校验失败")
                elif jna_re.match(name):
                    inner = zipfile.ZipFile(io.BytesIO(check.read(name)))
                    if inner.testzip() is not None:
                        raise RuntimeError("裁剪后的 jna 校验失败")

        os.replace(tmp_out, args.out)
    except Exception:
        try:
            if os.path.exists(tmp_out):
                os.remove(tmp_out)
        except OSError:
            pass
        raise

    dst_size = os.path.getsize(args.out)
    print(
        "已按 %s/%s 裁剪后端 jar：%.1f MB -> %.1f MB（%.1f 秒）"
        % (args.platform, args.arch, src_size / 1e6, dst_size / 1e6, time.time() - t0)
    )
    print("  保留 wheel：%s" % (", ".join(os.path.basename(x) for x in kept_wheels) or "无"))
    print(
        "  剔除 wheel：%s"
        % (", ".join(os.path.basename(x) for x in skipped_wheels) or "无")
    )
    print("  SQLite 原生库：%s" % ", ".join(sqlite_dirs))
    print("  JNA 原生库：%s" % jna_native)
    print("  Snappy 原生库：%s" % snappy_native)
    print("  移除非 Lite 运行期依赖：%s" % (", ".join(os.path.basename(x) for x in dropped_jars) or "无"))
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:  # noqa: BLE001
        print("错误：%s" % exc, file=sys.stderr)
        sys.exit(1)
