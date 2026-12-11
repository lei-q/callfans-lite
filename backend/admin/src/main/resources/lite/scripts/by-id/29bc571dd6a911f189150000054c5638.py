"""
B站（哔哩哔哩）视频投稿脚本 - 从相册选择视频并投稿

流水线：登录检查 → 底部「+」投稿入口 → 选择「上传」→ 相册选视频 → 下一步 →
填写稿件标题 → 点击发布 → 清理素材。
结构对齐小红书图文发布（script/xhs/base/xhs_note_publisher.py）与微博视频发布
（script/weibo/weibo_video_publisher.py）。 定位器说明：本脚本内的 content-desc / text / resource-id / XPath 均为基于 B 站已知
界面结构的「尽力而为」写法，未经真机采样校验。投稿入口/上传tab/稿件信息页的标题·简介·
分区·标签·发布按钮，在不同 B 站版本差异较大，上线前必须在目标设备上用 PageInspector
逐页复核并校准。视频上传耗时较长，等待窗口按实际情况调整。
"""
import sys
import os
from dataclasses import dataclass, field
from typing import Optional

from appium.webdriver.common.appiumby import AppiumBy
from appium.webdriver.extensions.android.nativekey import AndroidKey

sys.path.append(os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))

from sma_autoui.engine import TaskRunner
from sma_autoui.driver import Driver, Device
from sma_autoui.common import logger, register_task_name
from sma_autoui.platform import Platform
from sma_autoui.config.script_args import BaseScriptArgs, add_dataclass_arguments, build_params, parse_multiline
from sma_autoui.platform.bilibili import BilibiliLoginChecker
from sma_autoui.platform.common.post_process import cleanup_media_files


@dataclass
class BilibiliVideoPublisherParams(BaseScriptArgs):
    """B站视频投稿脚本业务参数"""
    folder_name: str = field(default="Movies", metadata={"help": "视频文件夹名"})
    text: str = field(default="", metadata={"help": "稿件标题", "required": True})
    file: Optional[str] = field(default=None, metadata={"help": "素材文件路径（保留参数）"})


class BilibiliVideoPublisher:
    """业务类：B站从相册选择视频并投稿"""

    # 本脚本产出的业务列：框架只管公共列，这些列在脚本里注册一次
    KEY_RESULT_FIELDS = [
        {"key": "action", "label": "动作", "type": "text"},
        {"key": "title", "label": "标题", "type": "text"},
        {"key": "content_type", "label": "内容类型", "type": "text"},
        {"key": "result", "label": "执行结果", "type": "text"},
    ]

    def __init__(self, driver: Driver, **kwargs):
        self.params = build_params(BilibiliVideoPublisherParams, kwargs)
        self.driver = driver
        self.job_id = self.params.job_id  # 关联外部任务调度系统，用于日志追踪与数据上报
        self.account_id = self.params.account_id
        self.login_checker = BilibiliLoginChecker(driver, account_id=self.account_id)

        # 业务参数
        self.folder_name = self.params.folder_name
        self.text = self.params.text.replace("\\n", "\n")

    def _open_publish_entry(self):
        """点击底部中央「+」投稿入口"""
        with self.driver.step("打开投稿入口", "Open Publish Entry"):
            plus_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ID, 'tv.danmaku.bili:id/home_publish_icon'),
                ],
                timeout=8,
                intent=("点击投稿入口", "Click publish entry"),
                critical=True,
            ).element
            plus_btn.click()
            self.driver.random_wait(2, 4)
            logger.info("已打开投稿菜单", "Publish menu opened")

    def _choose_upload(self):
        """在投稿菜单中选择「上传」（从本地相册导入，而非现场拍摄）"""
        with self.driver.step("选择上传", "Choose Upload"):
            upload_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//*[contains(@text,"上传")]'),
                    (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().textContains("上传")'),
                ],
                timeout=8,
                intent=("点击上传入口", "Click upload entry"),
                critical=True,
            ).element
            upload_btn.click()
            self.driver.random_wait(3, 5)

    # def _select_folder(self):
    #     """（可选）进入指定视频文件夹；找不到文件夹则停留在全部资源"""
    #     with self.driver.step("进入素材文件夹", "Select Media Folder"):
    #         # 点击最近项目
    #         nearly_project_btn = self.driver.smart_find(
    #             locators=[
    #                 (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().text("最近项目")'),
    #             ],
    #             timeout=5,
    #             intent=("点击最近项目", "Click最近项目"),
    #             critical=True,
    #         )
    #         nearly_project_btn.click()

            # all_btn = self.driver.smart_find(
            #     locators=[
            #         (AppiumBy.XPATH, f'//android.widget.TextView[@text="{self.folder_name}"]'),
            #         (AppiumBy.ANDROID_UIAUTOMATOR, f'new UiSelector().text("{self.folder_name}")'),
            #     ],
            #     timeout=5,
            #     intent=("选择素材文件夹", "Select media folder"),
            #     critical=False,
            # )
            # if all_btn:
            #     all_btn.click()
            #     self.driver.random_wait(2, 3)
            #     logger.info("已进入文件夹: {}", "Entered folder: {}", self.folder_name)
            # else:
            #     logger.info("未找到文件夹 {}，使用默认全部资源", "Folder {} not found, using default all",
            #                 self.folder_name, self.folder_name)

    def _choose_video(self):
        """在相册中选择最新的一个视频（视频通常带时长角标，倒序选第一个）"""
        with self.driver.step("选择视频", "Choose Video"):
            video_item = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH,
                     '//android.widget.GridView[@resource-id="tv.danmaku.bili:id/rv_media_list"]/android.widget.FrameLayout[1]'),
                     (AppiumBy.XPATH,
                      '//android.widget.RecyclerView[@resource-id="tv.danmaku.bili:id/rv_media_list"]/android.widget.FrameLayout[1]'),
                    (AppiumBy.ID, 'tv.danmaku.bili:id/sdv_cover'),
                ],
                timeout=10,
                intent=("选择视频", "Select latest video"),
                critical=True,
            ).element
            video_item.click()
            self.driver.random_wait(2, 4)
        self.driver.record(("上传素材", "uploading media"), subject=self.text[:20],
                           result=("已选择待投稿视频", "Video selected for submission"))

    def _confirm_and_next(self):
        """确认选择并进入稿件信息页（预览/编辑后点下一步）"""

        with self.driver.step("确认并进入下一步", "Confirm And Next"):
            next_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ID, 'tv.danmaku.bili:id/llPublish0'),
                    (AppiumBy.ID, 'tv.danmaku.bili:id/tvPublish0Text'),
                ],
                timeout=8,
                intent=("点击下一步", "Click next"),
                critical=True,
            ).element
            next_btn.click()
            # 视频解析/预览生成耗时
            self.driver.random_wait(8, 14)

    def _fill_title(self):
        """填写稿件标题"""
        with self.driver.step("填写标题", "Fill Title"):
            title_input = self.driver.find_element(
                locators=[
                    (AppiumBy.ID, 'tv.danmaku.bili:id/et_title'),
                ],
                timeout=8,
                intent=("点击标题输入框", "Click title input"),
                critical=True,
            ).element
            title_input.click()
            self.driver.random_wait(1)
            title_input.send_keys(self.text)
            self.driver.press_keycode(AndroidKey.ENTER)
            logger.info("标题已填写", "Title filled")
            self.driver.record(("填写标题", "filling the title"), subject=self.text[:20],
                               result=("稿件标题已填入", "Title filled"))

    def _submit(self):
        """点击发布按钮提交投稿"""
        with self.driver.step("提交投稿", "Submit Post"):
            pub_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ID, 'tv.danmaku.bili:id/tv_upper_publish'),
                ],
                timeout=8,
                intent=("点击发布", "Click publish"),
                critical=True,
            ).element
            pub_btn.click()
            logger.info("已点击发布，等待上传", "Clicked publish, waiting for upload")
            # 选择内容无需标注
            annotation_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().text("内容无需标注")'),
                ],
                timeout=8,
                intent=("选择内容无需标注", "Select content without annotation"),
            ).element
            if annotation_btn:
                annotation_btn.click()
            # 点击发布视频
            publish_video_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ID, 'tv.danmaku.bili:id/tv_publish_video'),
                ],
                timeout=8,
                intent=("点击发布视频", "Click publish video"),
            ).element
            if publish_video_btn:
                publish_video_btn.click()
            self.driver.record(("发布作品", "publishing post"), subject=self.text[:20],
                               result=("已提交投稿，等待上传", "Submitted, waiting for upload"))

            try:
                kr = self.driver.key_result
                if not getattr(self, "_key_result_registered", False):
                    kr.register_fields(self.KEY_RESULT_FIELDS)
                    self._key_result_registered = True
                kr.configure(account_id=self.account_id, action="publish")
                kr.add(action="publish", title=self.text,
                       content_type="视频", result="发布成功")
            except Exception as e:
                logger.warning("写入关键结果失败: {}", "Failed to write key result: {}", e)

            # 视频上传+转码耗时较长
            self.driver.random_wait(200)

    def run_flow(self):
        """主业务流"""
        # 检查登录状态并同步到数据库
        self.login_checker.ensure_logged_in()

        self.driver.record(("开始投稿", "starting the submission"), subject=self.text[:20],
                           result=("已进入投稿流程", "Submission flow started"))

        self._open_publish_entry()
        self._choose_upload()
        # self._select_folder()
        self._choose_video()
        self._confirm_and_next()

        self._fill_title()

        self._submit()

        # 清理素材文件
        cleanup_media_files(self.driver, folder_name=self.folder_name)

        logger.info("B站视频投稿任务完成", "Bilibili video publishing task completed")


# ==============================================================
# 程序入口：组装底层引擎，驱动业务类运行
# ==============================================================
if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser()
    add_dataclass_arguments(parser, BilibiliVideoPublisherParams)
    args = parser.parse_args()

    package_info = (Platform.BILIBILI.package, Platform.BILIBILI.activity)

    device = Device(device_name=args.deviceName, adb_port=args.adbPort)
    desired_caps = {
        "platformName": "Android",
        "platformVersion": args.platformVersion,
        "deviceName": args.deviceName,
        "udid": args.deviceName,
        "automationName": "UiAutomator2",
        "appPackage": package_info[0],
        "appActivity": package_info[1],
        "noReset": True,
        "fullReset": False,
        "forceAppLaunch": True,
        "systemPort": args.systemPort,
        "adbPort": args.adbPort,
        "newCommandTimeout": 2400,
        "skipDeviceInitialization": True,
        "skipUnlock": True,
        "autoGrantPermissions": True,
        "disableWindowAnimation": True,
        "uiautomator2ServerLaunchTimeout": 300000,
    }
    driver = Driver(device=device, appium_url=args.appium_url, job_id=args.job_id,
                    desired_caps=desired_caps, app_name=Platform.BILIBILI.app_name, app_version="1.0.0",
                    task_name=register_task_name("B站视频投稿", "Bilibili Video Publisher"))

    publisher = BilibiliVideoPublisher(driver=driver, **vars(args))
    TaskRunner(driver=driver).run(task_func=publisher.run_flow)
