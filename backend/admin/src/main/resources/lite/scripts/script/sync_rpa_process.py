# -*- coding: utf-8 -*-
"""RPA 流程脚本同步工具

将 script/ 目录下的 Python 脚本代码同步到 ``rpa`` 库的 ``rpa_process`` 表。
**仅当表中已存在 ``name`` 与脚本文件名（不含扩展名）相同，且 ``type`` / ``version``
匹配（默认 PYTHON / latest）的记录时，才刷新该记录的 ``code``**（及 ``update_time``），并保留平台侧的
``variables`` / ``flow`` 等配置；DB 中无同名记录时跳过（不新增），
避免产生未在平台配置过的脏数据。

目标选取（targets 列表，可指定多个；空列表或含 all 表示全量更新）：

- 文件夹名 : script/ 下的子目录名（支持多级，如 ``tiktok/live``），同步其中全部 .py
- 文件名   : 脚本文件名（可带/不带 .py；裸文件名会在 script/ 下递归查找）
- all/空   : 全量更新 script/ 下所有 .py

全量模式默认排除 script/test/、script/old/ 与本工具自身，可用 excludes 追加。

本工具不使用命令行参数，直接硬编码调用 ``sync()``::

    sync()                                    # 全量更新
    sync(["xhs"])                             # 同步 script/xhs/ 文件夹
    sync(["tiktok/live"])                     # 同步子文件夹
    sync(["xhs_nested_comment"])              # 同步单个脚本
    sync(["xhs_nested_comment", "weibo_nurturing"])
    sync(["xhs"], dry_run=True)               # 只预览更新清单，不写库

也可直接修改下方 TARGETS 等硬编码配置后运行本文件。
"""
import ast
import os
import sys
import time

sys.path.append(os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))


# Windows 控制台默认 GBK，重配 stdout 为 UTF-8，避免日志中的 emoji/中文抛 UnicodeEncodeError
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

from sma_autoui.common import logger
from sma_autoui.common.db import Database

# ================================================================
#  常量定义
# ================================================================
SCRIPT_REL_DIR = "script"
"""脚本目录相对仓库根的路径"""

RPA_PROCESS_TABLE = "rpa_process"
"""rpa 库中的固定表名（外部平台表，不套环境表名前缀，故不走 Config.db_table()）"""

ALL_KEYWORDS = ("", "all")
"""表示"全量更新"的位置参数取值（省略参数时同样视为全量）"""

DEFAULT_EXCLUDES = [
    "script/test/",
    "script/old/",
    "script/sync_rpa_process.py",
]
"""默认排除项：测试目录、废弃目录、本工具自身"""

# ================================================================
#  硬编码调用配置（直接运行本文件时生效，按需修改）
# ================================================================
TARGETS = []
"""同步目标: [] / ["all"] = 全量; ["xhs"] = 文件夹; ["xhs_nested_comment"] = 单文件；可多个"""

DRY_RUN = False
"""True = 只预览更新清单，不写库"""

UPDATE_REMARK = False
"""True = 更新 code 时同时用 docstring 首行刷新 remark（默认保留平台原值）"""

USER_ID = None
"""写入 update_user_id 的用户 ID（None = 不改动）"""

EXTRA_EXCLUDES = []
"""全量模式追加排除项（目录以 / 结尾）"""


# ================================================================
#  文件收集与目标解析
# ================================================================
def get_root() -> str:
    """仓库根目录（本工具固定位于 <root>/script/ 下，无需依赖 git）"""
    return os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def _rel_posix(root: str, path: str) -> str:
    """计算相对仓库根的 posix 风格相对路径"""
    return os.path.relpath(path, root).replace(os.sep, "/")


def _is_excluded(rel: str, excludes: list) -> bool:
    """判断相对路径是否命中排除项（目录项以 / 结尾做前缀匹配，文件项做精确匹配）"""
    for ex in excludes:
        if ex.endswith("/"):
            if rel.startswith(ex):
                return True
        elif rel == ex:
            return True
    return False


def _walk_py(dirpath: str):
    """递归_yield_ 目录下所有 .py 文件（剪枝 __pycache__）"""
    for dp, dirnames, filenames in os.walk(dirpath):
        dirnames[:] = [d for d in dirnames if d != "__pycache__"]
        for fn in filenames:
            if fn.endswith(".py"):
                yield os.path.join(dp, fn)


def _resolve_one(root: str, target: str) -> list:
    """解析单个目标为文件列表：文件夹名 > 文件路径 > 裸文件名递归查找"""
    script_dir = os.path.join(root, SCRIPT_REL_DIR)
    base = os.path.join(script_dir, target)

    # 1) script/ 下的文件夹名（支持多级，如 tiktok/live）
    if os.path.isdir(base):
        return list(_walk_py(base))

    # 2) 文件路径（可带/不带 .py）
    if os.path.isfile(base):
        return [base]
    if os.path.isfile(base + ".py"):
        return [base + ".py"]

    # 3) 裸文件名：在 script/ 下递归按文件名（不含扩展名）查找（兼容带 .py 的写法）
    stem = target[:-3] if target.endswith(".py") else target
    matches = [p for p in _walk_py(script_dir)
               if os.path.splitext(os.path.basename(p))[0] == stem]
    if not matches:
        logger.warning("未找到目标（非 script/ 下文件夹名或脚本文件名）: {}",
                       "Target not found (not a folder/script name under script/): {}", target)
    elif len(matches) > 1:
        logger.warning("文件名匹配到多个脚本，全部纳入: {} -> {}",
                       "Name matched multiple scripts, all included: {} -> {}",
                       target, [ _rel_posix(root, p) for p in matches ])
    return matches


def resolve_targets(root: str, targets: list, excludes: list) -> list:
    """按位置参数收集待同步文件（绝对路径列表，去重排序）

    - 省略参数或含 all → 全量（应用排除项）
    - 否则逐个目标解析（显式指定的文件夹/文件不再套用默认排除项）
    """
    wanted = [t.strip().replace(os.sep, "/").strip("/") for t in (targets or [])]
    if not wanted or any(t in ALL_KEYWORDS for t in wanted):
        return sorted(p for p in _walk_py(os.path.join(root, SCRIPT_REL_DIR))
                      if not _is_excluded(_rel_posix(root, p), excludes))

    files = []
    for t in wanted:
        files.extend(_resolve_one(root, t))
    return sorted(dict.fromkeys(files))


# ================================================================
#  脚本元信息提取
# ================================================================
def read_script(path: str) -> str:
    """读取脚本源码（显式 UTF-8，避免 Windows 默认 GBK 解码失败）"""
    with open(path, "r", encoding="utf-8") as f:
        return f.read()


def extract_remark(code: str, path: str) -> str:
    """提取模块 docstring 首行作为 remark（解析失败时返回空串）"""
    try:
        tree = ast.parse(code, filename=path)
        doc = ast.get_docstring(tree) or ""
    except Exception:
        return ""
    return next((line.strip() for line in doc.splitlines() if line.strip()), "")


# ================================================================
#  单文件更新（name 必须与脚本文件名相同才更新 code）
# ================================================================
def sync_one(db, path: str, rel: str, code: str, remark: str, now: int, opts: dict) -> str:
    """按 name 精确匹配 rpa_process 记录并刷新 code

    Returns:
        动作标识: update / dry-update / skip（DB 无同名记录时跳过，不新增）
    """
    name = os.path.splitext(os.path.basename(path))[0][:50]

    row = db.fetch_one(
        "SELECT id, name FROM {} WHERE name = %s AND type = %s AND version = %s LIMIT 1".format(RPA_PROCESS_TABLE),
        (name, opts["type"], opts["version"]),
    )

    # 名称校验：仅当 DB 记录的 name 与脚本文件名完全相同时才更新 code
    if not row or row["name"] != name:
        logger.warning("跳过（DB 无同名记录，不新增）: {} ({})",
                       "Skipped (no row with same name, no insert): {} ({})", name, rel)
        return "skip"

    # 已存在：只刷新 code / update_time，保留平台侧 variables、flow 等配置
    fields = ["code = %s", "update_time = %s"]
    params = [code, now]
    if opts["update_remark"]:
        fields.append("remark = %s")
        params.append(remark)
    if opts["user_id"] is not None:
        fields.append("update_user_id = %s")
        params.append(opts["user_id"])
    params.append(row["id"])
    if opts["dry_run"]:
        return "dry-update"
    db.execute(
        "UPDATE {} SET {} WHERE id = %s".format(RPA_PROCESS_TABLE, ", ".join(fields)),
        tuple(params),
    )
    logger.info("更新: {} ({})", "Updated: {} ({})", name, rel)
    return "update"


# ================================================================
#  主流程
# ================================================================
def sync(targets=None, type="PYTHON", version="latest", user_id=None,
         update_remark=False, excludes=None, dry_run=False,
         db_host=None, db_port=None, db_user=None, db_password=None,
         db_name="rpa") -> int:
    """同步脚本代码到 rpa_process 表（硬编码调用入口，不使用命令行参数）

    Args:
        targets: 同步目标列表（文件夹名 / 文件名 / all）；空或含 all 为全量
        type / version: rpa_process 的 type / version 匹配条件
        user_id: 写入 update_user_id 的用户 ID（None 不改动）
        update_remark: 是否同时用 docstring 首行刷新 remark
        excludes: 全量模式追加排除项（目录以 / 结尾）
        dry_run: 只预览更新清单，不写库
        db_*: 数据库连接覆盖项（默认沿用项目 Config；库名默认 rpa，可用 db_name 覆盖）

    Returns:
        退出码: 0 成功 / 1 存在失败或数据库异常
    """
    opts = {"type": type, "version": version, "user_id": user_id,
            "update_remark": update_remark, "dry_run": dry_run}
    root = get_root()

    # 1. 收集待同步文件
    files = resolve_targets(root, targets, DEFAULT_EXCLUDES + (excludes or []))
    if not files:
        logger.info("没有需要同步的脚本文件", "No script files to sync")
        return 0

    logger.info("待同步脚本共 {} 个:", "Scripts to sync ({}):", len(files))
    for p in files:
        logger.info("   - {}", "   - {}", _rel_posix(root, p))

    # 2. 连接 rpa 库（连接参数默认沿用项目 Config，可被入参覆盖）
    db = Database(
        host=db_host,
        port=db_port,
        user=db_user,
        password=db_password,
        db=db_name,
    )
    try:
        with db:
            now = int(time.time())
            stats = {"update": 0, "skip": 0, "fail": 0}
            skipped_names = []
            seen_names = {}

            for path in files:
                rel = _rel_posix(root, path)
                name = os.path.splitext(os.path.basename(path))[0][:50]
                # 同名脚本（不同目录）会命中同一条记录，仅同步第一个并告警
                if name in seen_names:
                    logger.warning("名称冲突跳过: {} 与 {} 同名 ({})",
                                   "Name conflict skip: {} vs {} (name={})",
                                   rel, seen_names[name], name)
                    continue
                seen_names[name] = rel
                try:
                    code = read_script(path)
                    remark = extract_remark(code, path)
                    action = sync_one(db, path, rel, code, remark, now, opts)
                    if action == "skip":
                        stats["skip"] += 1
                        skipped_names.append(name)
                    else:
                        stats["update"] += 1
                except Exception as e:
                    stats["fail"] += 1
                    logger.error("同步失败: {} 原因: {}", "Sync failed: {} reason: {}", rel, e)
    except Exception as e:
        logger.critical("数据库连接/执行失败: {}", "DB connect/execute failed: {}", e)
        return 1

    # 3. 汇总报告
    tag = "（dry-run 预览）" if dry_run else ""
    logger.info("同步完成{}: 更新 {}, 跳过(无同名记录) {}, 失败 {}",
                "Sync done{}: updated {}, skipped(no matching name) {}, failed {}",
                tag, stats["update"], stats["skip"], stats["fail"])
    if skipped_names:
        logger.info("跳过的脚本（DB 无同名记录）共 {} 个:", "Skipped (no matching record) {}:", len(skipped_names))
        for n in skipped_names:
            logger.info("   - {}", "   - {}", n)
    return 1 if stats["fail"] else 0


if __name__ == "__main__":
    # 按需硬编码调用，例如:
    # 设置环境
    from sma_autoui.config import Config

    Config.switch_network_mode("host")
    #   sync(["xhs"])                       # 同步 script/xhs/ 文件夹
    #   sync(["xhs_nested_comment"])        # 同步单个脚本
    #   sync(["xhs"], dry_run=True)         # 只预览不写库
    sys.exit(sync(TARGETS, user_id=USER_ID, update_remark=UPDATE_REMARK,
                  excludes=EXTRA_EXCLUDES, dry_run=DRY_RUN))
