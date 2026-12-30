#!/usr/bin/env python3
"""为 Lite 桌面版构建精简 JRE（jlink），三平台共用。

在 `ALL-MODULE-PATH` 基础上剔除只在开发/调试阶段用到的 JDK 工具模块：
  - javac/编译器实现（jdk.compiler，保留 java.compiler API）
  - javadoc / jshell / jlink / jpackage / jartool / jdeps / jdi / jdwp / hotspot.agent
  - jstatd / jcmd / jconsole / editpad / internal.ed / internal.le / internal.opt / internal.vm.ci
  - incubator.vector / incubator.foreign / jfr / management.jfr / sctp

运行期仍保留 java.se、java.desktop、java.xml、java.naming、java.sql、jdk.localedata、
jdk.charsets、jdk.crypto.*、jdk.unsupported、jdk.zipfs、jdk.httpserver、jdk.management 等业务需要的模块。
同时删除 jlink 产物里仅供编译期使用的 lib/ct.sym。

用法：
  python3 scripts/build-lite-runtime.py --jdk <JDK> [--module-path <目标架构 jdk/jmods>] --output <runtime 目录>
"""
import argparse
import os
import shutil
import subprocess
import sys

# Windows 控制台默认代码页可能无法编码中文日志
for _stream in (sys.stdout, sys.stderr):
    try:
        _stream.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

EXCLUDED_MODULES = {
    "jdk.compiler",
    "jdk.hotspot.agent",
    "jdk.javadoc",
    "jdk.jdi",
    "jdk.jdeps",
    "jdk.jpackage",
    "jdk.jshell",
    "jdk.jlink",
    "jdk.jartool",
    "jdk.jdwp.agent",
    "jdk.jcmd",
    "jdk.jstatd",
    "jdk.jconsole",
    "jdk.editpad",
    "jdk.internal.ed",
    "jdk.internal.le",
    "jdk.internal.opt",
    "jdk.internal.vm.ci",
    "jdk.incubator.vector",
    "jdk.incubator.foreign",
    "jdk.jfr",
    "jdk.management.jfr",
    "jdk.sctp",
}


def exe(jdk: str, name: str) -> str:
    base = os.path.join(jdk, "bin", name)
    return base + ".exe" if os.name == "nt" and os.path.exists(base + ".exe") else base


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--jdk", required=True, help="执行 jlink 的 JDK（同目标架构，或交叉打包时的宿主机 JDK）")
    ap.add_argument("--module-path", default="", help="jmods 目录（交叉打包时指向目标架构 JDK 的 jmods）")
    ap.add_argument("--output", required=True, help="jlink 输出目录（必须不存在）")
    ap.add_argument("--compress", default="2")
    args = ap.parse_args()

    java = exe(args.jdk, "java")
    jlink = exe(args.jdk, "jlink")
    mod_path = args.module_path or os.path.join(args.jdk, "jmods")
    if not os.path.isfile(java) or not os.path.isfile(jlink):
        print("JDK 中找不到 java/jlink：%s" % args.jdk, file=sys.stderr)
        return 2
    if not os.path.isdir(mod_path):
        print("找不到 jmods：%s" % mod_path, file=sys.stderr)
        return 2

    out = subprocess.run([java, "--list-modules"], capture_output=True, text=True, check=True)
    all_modules = [line.split("@")[0].strip() for line in out.stdout.splitlines() if line.strip()]
    kept = [m for m in all_modules if m not in EXCLUDED_MODULES]
    dropped = [m for m in all_modules if m in EXCLUDED_MODULES]
    if not kept:
        print("JDK 模块列表为空", file=sys.stderr)
        return 1

    if os.path.exists(args.output):
        shutil.rmtree(args.output)
    cmd = [
        jlink,
        "--module-path",
        mod_path,
        "--add-modules",
        ",".join(kept),
        "--output",
        args.output,
        "--strip-debug",
        "--no-header-files",
        "--no-man-pages",
        "--compress=%s" % args.compress,
        # jdk.localedata 约 10MB：只保留界面支持的中/英/越/泰语言数据（其它语言自动回退英文）
        "--include-locales",
        "en,zh,vi,th",
    ]
    r = subprocess.run(cmd)
    if r.returncode != 0:
        return r.returncode

    ct_sym = os.path.join(args.output, "lib", "ct.sym")
    if os.path.exists(ct_sym):
        os.remove(ct_sym)

    total = 0
    for root, _dirs, files in os.walk(args.output):
        for f in files:
            p = os.path.join(root, f)
            if os.path.isfile(p) and not os.path.islink(p):
                total += os.path.getsize(p)
    print(
        "已构建 Lite JRE：%s（保留 %d 个模块，剔除 %d 个：%s；%.1f MB）"
        % (args.output, len(kept), len(dropped), ", ".join(dropped), total / 1e6)
    )
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:  # noqa: BLE001
        print("错误：%s" % exc, file=sys.stderr)
        sys.exit(1)
