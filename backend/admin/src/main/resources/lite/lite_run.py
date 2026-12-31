# -*- coding: utf-8 -*-
"""CallFans Lite 脚本启动器：先用环境变量覆盖 sma-autoui 的写死配置（库本身不读环境变量，见 PLAN §4.2.10），再以 __main__ 运行脚本。
用法：python -u lite_run.py <脚本.py> [脚本参数…]
不修改 sma-autoui 源码；库以后支持 lite 网络模式后，这个文件可以删。"""
import os, sys, runpy

def _apply():
    try:
        from sma_autoui.config import Config
    except Exception as e:  # 库没装好：让脚本自己报错，不在这里吞
        print("[lite] 无法导入 sma_autoui.config：%s" % e, flush=True)
        return
    mapping = {  # 环境变量 -> Config 属性（类型由原值决定）
        "SERVER_URL": "SERVER_URL", "REDIS_HOST": "REDIS_HOST", "REDIS_PORT": "REDIS_PORT", "REDIS_DB": "REDIS_DB",
        "REDIS_PASSWORD": "REDIS_PASSWORD", "DB_HOST": "DB_HOST", "DB_PORT": "DB_PORT",
        "TDENGINE_HOST": "TDENGINE_HOST",
    }
    for env, attr in mapping.items():
        if env in os.environ and hasattr(Config, attr):
            old = getattr(Config, attr)
            v = os.environ[env]
            try: v = type(old)(v) if old is not None and not isinstance(old, str) else v
            except Exception: pass
            setattr(Config, attr, v)

def _compat():
    """现网部分旧脚本（约三成）按旧版库写：`from sma_autoui.common import upload_image / upload_document / FileSync / RedisReporter / short_url_to_long`。
    新版库（2026-11-16 起）把这些从 common 门面移除了。这里原样补回门面名字（实现取自旧版库，上传仍走 Java 的 /social/device/task/*）。
    `sma_autoui.flows`（已于 2026-10-05 并入 ai 包）和 `common.notifier` 没法补，用到它们的脚本仍会失败。"""
    try:
        import sma_autoui.common as common
        from sma_autoui.config import Config
    except Exception:
        return
    import os, time

    if not hasattr(common, "RedisReporter"):
        try:
            from sma_autoui.common.report import RedisReporter
            common.RedisReporter = RedisReporter
        except Exception:
            pass

    def _server():
        return Config.get_image_upload_server_url()

    def _run(fn, async_upload):
        try:
            from sma_autoui.common.report.base import submit_async
            return submit_async(fn, async_run=async_upload)
        except Exception:
            return fn()

    def _ok(resp):
        try:
            from sma_autoui.common.report.base import is_biz_success
            return is_biz_success(resp)
        except Exception:
            return resp.status_code == 200

    def upload_image(text, b64_image, job_id, server_url=None, async_upload=True, callback=None, compress_scale=2 / 3):
        import requests
        server_url = server_url or _server()
        name = "%s_%d.png" % (text, int(time.time()))
        def _do():
            try:
                resp = requests.post("%s/social/device/task/upload/%s" % (server_url, job_id),
                                     json={"files": [{"file": b64_image, "fileName": name}]}, timeout=30)
                good = _ok(resp)
            except Exception as e:
                print("[lite] 图片上传异常：%s" % e, flush=True); good = False
            if callback: callback(good)
            return good
        return _run(_do, async_upload)

    def upload_document(file_path, job_id, server_url=None, async_upload=True, callback=None):
        import requests
        server_url = server_url or _server()
        if not os.path.exists(file_path):
            print("[lite] 文件不存在：%s" % file_path, flush=True)
            if callback: callback(False)
            return False
        name = os.path.basename(file_path)
        def _do():
            try:
                with open(file_path, "rb") as f:
                    resp = requests.post("%s/social/device/task/doc/upload/%s" % (server_url, job_id),
                                         files={"documents": (name, f, "application/octet-stream")}, data={"documents": name}, timeout=30)
                good = _ok(resp)
            except Exception as e:
                print("[lite] 文档上传异常：%s" % e, flush=True); good = False
            if callback: callback(good)
            return good
        return _run(_do, async_upload)

    def short_url_to_long(short_url, timeout=10, proxy=None):
        import requests
        try:
            r = requests.get(short_url, headers={"User-Agent": "Mozilla/5.0"}, allow_redirects=False, timeout=timeout,
                             proxies={"http": proxy, "https": proxy} if proxy else None)
            if r.status_code in (301, 302, 307, 308) and r.headers.get("Location"):
                return r.headers["Location"]
        except Exception as e:
            print("[lite] 短链还原失败：%s" % e, flush=True)
        return short_url

    class FileSync:
        """旧版是 SFTP 推文件给数据处理服务；Lite 没有这个服务，调用时明确报出并返回失败，不假装成功。"""
        def __init__(self, *a, **k):
            print("[lite] FileSync（SFTP）在 Lite 里不可用：没有数据处理服务", flush=True)
        def push_to_remote(self, *a, **k):
            print("[lite] FileSync.push_to_remote 被调用：Lite 不支持，已跳过", flush=True)
            return None
        def __getattr__(self, name):
            def _nop(*a, **k):
                print("[lite] FileSync.%s 被调用：Lite 不支持，已跳过" % name, flush=True)
                return None
            return _nop

    for n, v in (("upload_image", upload_image), ("upload_document", upload_document), ("short_url_to_long", short_url_to_long), ("FileSync", FileSync)):
        if not hasattr(common, n):
            setattr(common, n, v)


def _compat_retry_lock():
    """兼容新版发布脚本的 ``driver.step(..., no_retry_after=True)``。

    不可逆步骤（提交/发布）成功后应禁止 TaskRunner 整体重试，避免重复发布。
    新版 sma-autoui 原生支持该参数；旧版 1.5.0 加固轮子的 Driver.step 不认它，
    会直接抛 TypeError。旧库下这里补上同名参数，并在步骤成功后打标记，
    任务后续失败时把异常标成不可重试，效果与新库一致。
    """
    try:
        import inspect
        from sma_autoui.driver import Driver
    except Exception:
        return
    try:
        if "no_retry_after" in inspect.signature(Driver.step).parameters:
            return
    except Exception:
        return
    orig_step = Driver.step

    class _LockedStep:
        def __init__(self, cm, driver):
            self._cm = cm
            self._driver = driver

        def __enter__(self):
            return self._cm.__enter__()

        def __exit__(self, exc_type, exc, tb):
            result = self._cm.__exit__(exc_type, exc, tb)
            if exc_type is None:
                try:
                    self._driver._lite_no_retry_after = True
                except Exception:
                    pass
            return result

    def step(self, zh_step_name, en_step_name=None, no_retry_after=False):
        cm = orig_step(self, zh_step_name, en_step_name)
        if not no_retry_after:
            return cm
        print("[lite] 兼容旧框架：步骤『%s』成功后禁止整体重试" % zh_step_name, flush=True)
        return _LockedStep(cm, self)

    try:
        Driver.step = step
    except Exception:
        return
    try:
        from sma_autoui.engine.runner import TaskRunner
        if getattr(TaskRunner.run, "_lite_retry_lock_wrapped", False):
            return
        orig_run = TaskRunner.run

        def run(self, task_func, *args, **kwargs):
            driver = getattr(self, "driver", None)
            if driver is not None:
                try:
                    driver._lite_no_retry_after = False
                except Exception:
                    pass

            def wrapped_task():
                try:
                    return task_func()
                except BaseException as exc:
                    if getattr(driver, "_lite_no_retry_after", False):
                        try:
                            setattr(exc, "retryable", False)
                        except Exception:
                            pass
                    raise

            try:
                import functools
                wrapped_task = functools.wraps(task_func)(wrapped_task)
            except Exception:
                pass
            return orig_run(self, wrapped_task, *args, **kwargs)

        run._lite_retry_lock_wrapped = True
        TaskRunner.run = run
    except Exception:
        pass


_apply()
_compat()
_compat_retry_lock()
if len(sys.argv) < 2:
    sys.exit("用法: lite_run.py <脚本.py> [参数…]")
script = sys.argv[1]
sys.argv = sys.argv[1:]
sys.path.insert(0, os.path.dirname(os.path.abspath(script)))
runpy.run_path(script, run_name="__main__")
