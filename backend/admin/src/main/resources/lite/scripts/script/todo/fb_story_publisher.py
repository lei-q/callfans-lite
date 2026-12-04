"""
Facebook Story Publisher - 基于新框架的 Facebook Story 发布脚本

业务逻辑参考 script/old/facebook_发布story帖.py，适配 sma_autoui 的 Driver/TaskRunner 架构：
    - 处理失败的帖子（清理残留）
    - 点击 Create story 创建 Story
    - 多选媒体文件
    - 设置权限（Friends → SAVE）
    - 点击 Share 发布
    - 清理素材文件
"""
import sys
import os
import random
from dataclasses import dataclass, field
from typing import Optional

from appium.webdriver.common.appiumby import AppiumBy
from appium.webdriver.extensions.android.nativekey import AndroidKey

sys.path.append(os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))

from sma_autoui.engine import TaskRunner
from sma_autoui.driver import Driver, Device
from sma_autoui.common import logger, register_task_name
from sma_autoui.platform import Platform
from sma_autoui.config.script_args import BaseScriptArgs, add_dataclass_arguments, build_params
from sma_autoui.platform.fb import FacebookLoginChecker
from sma_autoui.platform.common.post_process import cleanup_media_files


@dataclass
class FacebookStoryPublisherParams(BaseScriptArgs):
    """Facebook Story 发布脚本业务参数"""
    folder_name: str = field(default="Movies", metadata={"help": "文件夹名称"})
    images_nums: int = field(default=1, metadata={"help": "图片数量"})
    file: Optional[str] = field(default=None, metadata={"help": "预留：平台下发的文件信息（当前流程未使用，素材仍从相册多选）"})


class FacebookStoryPublisher:
    """Facebook Story 发布业务类"""

    def __init__(self, driver: Driver, **kwargs):
        self.params = build_params(FacebookStoryPublisherParams, kwargs)
        self.driver = driver
        self.job_id = self.params.job_id  # 关联外部任务调度系统，用于日志追踪与数据上报
        self.account_id = self.params.account_id
        self.login_checker = FacebookLoginChecker(driver, account_id=self.account_id)

        # 业务参数
        self.folder_name = self.params.folder_name
        self.images_nums = self.params.images_nums
        self.file = self.params.file


    # ================================================================
    #  处理失败帖子 & 准备发帖
    # ================================================================
    def _ready_story(self):
        """准备 Story 发帖界面：处理失败帖子并点击 Create story"""
        with self.driver.step("准备 Story 发帖", "Prepare Story"):
            self.driver.random_wait(3, 5)

            # 检测是否有失败的帖子需要清理
            friends_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Friends"]'),
                ],
                timeout=5,
                intent=("检测失败的帖子", "Detect failed post"),
                critical=False,
            ).element
            if friends_btn:
                logger.info("检测到失败的帖子，正在清理...", "Detected failed post, cleaning up...")
                close_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Close"]'),
                    ],
                    timeout=5,
                    intent=("点击 Close", "Click Close"),
                    critical=False,
                ).element
                if close_btn:
                    close_btn.click()
                    self.driver.random_wait(1, 3)

                    discard_btn = self.driver.find_element(
                        locators=[
                            (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Discard post"]'),
                        ],
                        timeout=5,
                        intent=("点击 Discard post", "Click Discard post"),
                        critical=False,
                    ).element
                    if discard_btn:
                        discard_btn.click()
                        logger.info("已清理失败帖子", "Discarded failed post")
                        self.driver.random_wait(2, 4)

            # 点击 Create story
            create_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Create story"]'),
                ],
                timeout=10,
                intent=("点击 Create story", "Click Create story"),
                critical=True,
            ).element
            create_btn.click()
            logger.info("已点击 Create story", "Clicked Create story")
            self.driver.random_wait(2, 4)

    # ================================================================
    #  选择文件
    # ================================================================
    def _select_files(self):
        """从相册选择媒体文件"""
        with self.driver.step("选择文件", "Select Files"):
            # 点击多选按钮
            select_multiple = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Select multiple"]'),
                ],
                timeout=5,
                intent=("点击多选按钮", "Click Select multiple"),
                critical=True,
            ).element
            select_multiple.click()
            logger.info("已进入多选模式", "Entered multi-select mode")
            self.driver.random_wait(2, 4)

            # 选择文件
            file_btns = self.driver.find_element(
                find_all=True,
                locators=[
                    (AppiumBy.XPATH, '//android.widget.GridView/android.widget.Button'),
                ],
                timeout=5,
                intent=("查找文件", "Find files"),
                critical=True,
            ).elements
            logger.info("检测到文件数量: {}", "Detected file count: {}", len(file_btns))

            for i in range(min(self.images_nums, len(file_btns))):
                file_btns[i].click()
                logger.info("已选择第 {} 个文件", "Selected file #{}", i + 1)
                self.driver.random_wait(1, 3)

            # 点击 Next
            next_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Next"]'),
                ],
                timeout=5,
                intent=("点击 Next", "Click Next"),
                critical=True,
            ).element
            next_btn.click()
            logger.info("已点击 Next", "Clicked Next")
            self.driver.random_wait(2, 4)
        self.driver.record(("上传素材", "uploading media"),
                          subject=(f"{self.images_nums} 个媒体文件",
                                   f"{self.images_nums} media files"),
                          result=(f"已选择 {self.images_nums} 个媒体文件",
                                  f"{self.images_nums} media files selected"))

    # ================================================================
    #  设置权限
    # ================================================================
    def _set_audience(self):
        """设置 Story 可见权限为 Friends"""
        with self.driver.step("设置权限", "Set Audience"):
            friends_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.view.ViewGroup[@content-desc="Friends"]'),
                ],
                timeout=3,
                intent=("打开权限选择", "Open audience selector"),
                critical=False,
            ).element
            if not friends_btn:
                logger.info("无需设置权限", "No audience setting needed")
                return

            friends_btn.click()
            self.driver.random_wait(1, 3)

            save_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().text("SAVE")'),
                ],
                timeout=3,
                intent=("点击 SAVE", "Click SAVE"),
                critical=True,
            ).element
            save_btn.click()
            self.driver.random_wait(2, 3)

            # 按返回键关闭权限弹窗
            self.driver.press_keycode(AndroidKey.BACK)
            self.driver.random_wait(2, 3)
            logger.info("已设置权限为 Friends", "Audience set to Friends")

    # ================================================================
    #  发布
    # ================================================================
    def _publish(self):
        """点击 Share 发布 Story"""
        with self.driver.step("发布 Story", "Publish Story"):
            share_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Share"]'),
                ],
                timeout=5,
                intent=("点击 Share 发布", "Click Share to publish"),
                critical=True,
            ).element
            share_btn.click()
            logger.info("已点击 Share 发布", "Clicked Share to publish")
            self.driver.record(("发布作品", "publishing post"),
                              subject=(f"Story（{self.images_nums}个媒体）",
                                       f"Story ({self.images_nums} media)"),
                              result=("已提交发布", "Submitted for publishing"))
            self.driver.random_wait(5, 8)

    # ================================================================
    #  主流程
    # ================================================================
    def run_flow(self):
        """Story 发布主流程"""
        # 检查登录状态
        self.login_checker.ensure_logged_in()

        logger.info("开始执行 Facebook Story 发布流程", "Starting Facebook Story publishing flow")

        self.driver.record(("开始发布", "starting the publish flow"),
                          subject=(f"Story（{self.images_nums}个媒体）",
                                   f"Story ({self.images_nums} media)"),
                          result=("已进入发布流程", "Publish flow started"))

        self._ready_story()
        self._select_files()
        self._set_audience()
        self._publish()

        self.driver.random_wait(3, 5)
        cleanup_media_files(self.driver, folder_name=self.folder_name)


        logger.info("Facebook Story 发布流程完成", "Facebook Story publishing completed")


# ==============================================================
# 程序入口
# ==============================================================
if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser()
    add_dataclass_arguments(parser, FacebookStoryPublisherParams)

    args = parser.parse_args()

    package_info = (Platform.FB.package, Platform.FB.activity)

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

    driver = Driver(
        device=device,
        appium_url=args.appium_url,
        job_id=args.job_id,
        desired_caps=desired_caps,
        app_name=Platform.FB.app_name,
        app_version="1.0.0",
        task_name=register_task_name("Facebook Story 发布", "Facebook Story Publisher"),
    )

    publisher = FacebookStoryPublisher(driver=driver, **vars(args))
    TaskRunner(driver=driver).run(
        task_func=publisher.run_flow,
    )
