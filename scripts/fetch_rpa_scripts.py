# -*- coding: utf-8 -*-
"""从 RPA 服务的 HTTP 接口拉取 `rpa_process` 里的 Python 脚本，生成「一个脚本一个文件」的随包脚本库。

等价于先 `rpa_process` 导出 CSV、再跑 export_rpa_scripts.py，只是不需要数据库凭据：

    python3 -I scripts/fetch_rpa_scripts.py \
        --base-url https://10.17.1.51/rpa/v1 \
        --out backend/admin/src/main/resources/lite/scripts/by-id \
        [--prune] [--dry-run]

接口（Django REST）：
    GET {base}/processes/?limit=100&offset=N        列表（id/name/type/update_time…）
    GET {base}/processes/{id}/                    详情（含 code）

处理规则与 export_rpa_scripts.py 保持一致：
- 只收 type=PYTHON、id 为 32 位十六进制、code 非空的行；
- 去掉文件开头的 BOM、统一 LF、保证结尾换行；
- `--prune` 删除输出目录里不在接口数据中的 .py，但 scripts/legacy-by-id.txt
  里补录的旧脚本（仍被应用功能引用、生产库已无）会保留；
- `--dry-run` 只报告写入/删除数量，不改文件。

证书：内网服务用自签证书，默认不校验（--insecure）；需要校验时传 --cafile。
"""
import argparse
import json
import os
import re
import ssl
import sys
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor

ID_RE = re.compile(r"^[0-9a-fA-F]{32}$")
LEGACY_MANIFEST = os.path.join(os.path.dirname(os.path.abspath(__file__)), "legacy-by-id.txt")


def norm_id(raw):
    return (raw or "").strip().replace("-", "").lower()


def read_legacy_ids(path):
    ids = set()
    if not os.path.isfile(path):
        return ids
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.split("#", 1)[0].strip()
            if not line:
                continue
            sid = norm_id(line)
            if not ID_RE.match(sid):
                sys.exit("补录清单里的 id 不合法：%s（%s）" % (line, path))
            ids.add(sid)
    return ids


def make_opener(insecure, cafile):
    if insecure:
        ctx = ssl._create_unverified_context()
    elif cafile:
        ctx = ssl.create_default_context(cafile=os.path.expanduser(cafile))
    else:
        ctx = ssl.create_default_context()
    return urllib.request.build_opener(urllib.request.HTTPSHandler(context=ctx))


def get_json(opener, url):
    with opener.open(url, timeout=30) as resp:
        return json.load(resp)


def fetch_all(opener, base):
    rows, url = [], base + "/processes/?limit=100&offset=0"
    while url:
        data = get_json(opener, url)
        rows.extend(data.get("results") or [])
        url = data.get("next")
    return rows


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base-url", required=True, help="RPA 服务地址，如 https://10.17.1.51/rpa/v1")
    ap.add_argument("--out", required=True, help="输出目录（随包脚本库 by-id）")
    ap.add_argument("--prune", action="store_true", help="删除不在接口数据里的旧 .py（保留补录清单）")
    ap.add_argument("--dry-run", action="store_true", help="只报告，不写文件")
    ap.add_argument("--insecure", action="store_true", help="不校验 TLS 证书（自签证书的内网服务）")
    ap.add_argument("--cafile", help="CA 证书路径（--insecure 未设置时使用）")
    ap.add_argument("--legacy-manifest", default=LEGACY_MANIFEST, help="补录脚本 id 清单")
    ap.add_argument("--workers", type=int, default=8, help="并发拉取详情数（默认 8）")
    a = ap.parse_args()

    base = a.base_url.rstrip("/")
    if base.endswith("/processes"):
        base = base[: -len("/processes")]
    opener = make_opener(a.insecure, a.cafile)

    rows = fetch_all(opener, base)
    python_rows = [r for r in rows if (r.get("type") or "").upper() == "PYTHON"]
    print("接口共 %d 个流程，其中 PYTHON %d 个" % (len(rows), len(python_rows)))

    def fetch(r):
        sid = norm_id(r.get("id"))
        if not ID_RE.match(sid):
            return sid, r.get("name"), None, "id 不是 32 位十六进制"
        try:
            detail = get_json(opener, "%s/processes/%s/" % (base, urllib.parse.quote(str(r["id"]))))
        except Exception as e:  # noqa: BLE001 - 单个失败不影响其它脚本
            return sid, r.get("name"), None, "拉取失败：%s" % e
        code = detail.get("code") or ""
        if not code.strip():
            return sid, r.get("name"), None, "code 为空"
        if code.startswith("﻿"):
            code = code.lstrip("﻿")
        code = code.replace("\r\n", "\n").replace("\r", "\n")
        if not code.endswith("\n"):
            code += "\n"
        return sid, r.get("name"), code, None

    with ThreadPoolExecutor(max_workers=max(1, a.workers)) as ex:
        results = list(ex.map(fetch, python_rows))

    out = os.path.expanduser(a.out)
    legacy = read_legacy_ids(os.path.expanduser(a.legacy_manifest))
    written, skipped = set(), []
    if not a.dry_run:
        os.makedirs(out, exist_ok=True)
    for sid, name, code, why in results:
        if why:
            skipped.append((sid, name, why))
            continue
        f = os.path.join(out, sid + ".py")
        written.add(sid + ".py")
        if a.dry_run:
            continue
        old = None
        if os.path.isfile(f):
            with open(f, "rb") as fp:
                old = fp.read()
        new = code.encode("utf-8")
        if old == new:
            continue
        tmp = f + ".tmp"
        with open(tmp, "wb") as fp:
            fp.write(new)
        os.replace(tmp, f)

    legacy_files = {sid + ".py" for sid in legacy}
    missing_legacy = sorted(legacy_files - set(os.listdir(out)) if os.path.isdir(out) else legacy_files)
    if missing_legacy:
        print("警告：补录清单里的 %d 个脚本缺少文件：%s" % (len(missing_legacy), ", ".join(missing_legacy)))

    pruned = []
    if a.prune and not a.dry_run:
        for name in sorted(os.listdir(out)):
            if name.endswith(".py") and name not in written and name not in legacy_files:
                os.remove(os.path.join(out, name))
                pruned.append(name)
    print("%s %d 个脚本 → %s" % ("将写入" if a.dry_run else "写入", len(written), out))
    if legacy_files:
        print("保留补录脚本 %d 个（清单 %s）" % (len(legacy_files - set(missing_legacy)), a.legacy_manifest))
    if a.prune:
        print("%s %d 个不在接口数据/补录清单里的旧脚本" % ("将删除" if a.dry_run else "删除", len(pruned)))
    if skipped:
        print("跳过 %d 个：" % len(skipped))
        for sid, name, why in skipped[:20]:
            print("  %s %s（%s）" % (sid, name, why))


if __name__ == "__main__":
    main()
