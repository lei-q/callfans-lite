# -*- coding: utf-8 -*-
"""把 RPA 平台的 rpa_process 导出（CSV）拆成「一个脚本一个 Python 文件」，文件名 = 脚本 id。

这些文件随安装包发布（classpath:lite/scripts/by-id/），启动时释放到
<home>/runtime/scripts/by-id/，LiteScriptRunner 按 process_id 直接查找、执行；
不再依赖 social_rpa_process.code，也不再使用按脚本名分目录的旧本地库。

用法：
    python3 -I scripts/export_rpa_scripts.py \
        --csv ~/Downloads/rpa_process.csv \
        --out backend/admin/src/main/resources/lite/scripts/by-id \
        [--prune]

--prune 会删掉输出目录里不在 CSV 中的 .py（用于「作废旧脚本」）。
只写 id 为 32 位十六进制的行；type 不是 PYTHON 的跳过并提示。
"""
import argparse
import csv
import os
import re
import sys

ID_RE = re.compile(r"^[0-9a-fA-F]{32}$")


def norm_id(raw):
    """id 统一成 32 位小写十六进制（CSV 里本来就不带连字符）"""
    return raw.strip().replace("-", "").lower()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--csv", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--prune", action="store_true")
    a = ap.parse_args()

    csv.field_size_limit(10 ** 9)
    with open(os.path.expanduser(a.csv), encoding="utf-8-sig", newline="") as f:
        rows = list(csv.DictReader(f))
    if not rows or "id" not in rows[0] or "code" not in rows[0]:
        sys.exit("CSV 缺少 id/code 列，这不是 rpa_process 导出？")

    out = os.path.expanduser(a.out)
    os.makedirs(out, exist_ok=True)
    written, skipped = set(), []
    for r in rows:
        sid = norm_id(r.get("id") or "")
        code = (r.get("code") or "").lstrip("﻿")
        if not ID_RE.match(sid):
            skipped.append((r.get("id"), r.get("name"), "id 不是 32 位十六进制"))
            continue
        if (r.get("type") or "PYTHON").upper() != "PYTHON":
            skipped.append((sid, r.get("name"), "type=%s" % r.get("type")))
            continue
        if not code.strip():
            skipped.append((sid, r.get("name"), "code 为空"))
            continue
        if not code.endswith("\n"):
            code += "\n"
        with open(os.path.join(out, sid + ".py"), "w", encoding="utf-8", newline="") as f:
            f.write(code)
        written.add(sid + ".py")

    pruned = []
    if a.prune:
        for name in sorted(os.listdir(out)):
            if name.endswith(".py") and name not in written:
                os.remove(os.path.join(out, name))
                pruned.append(name)

    print("写入 %d 个脚本 → %s" % (len(written), out))
    if pruned:
        print("删除 %d 个不在 CSV 里的旧脚本：%s" % (len(pruned), ", ".join(pruned[:10])))
    if skipped:
        print("跳过 %d 行：" % len(skipped))
        for sid, name, why in skipped[:20]:
            print("  %s %s（%s）" % (sid, name, why))


if __name__ == "__main__":
    main()