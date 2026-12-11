import sys
import os

# Allow importing sma_autoui from parent directory
sys.path.append(os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..')))

from sma_autoui.engine import TaskRunner
from sma_autoui.driver import Driver, Device
from sma_autoui.common import logger, upload_image


class TestSuite:
    """通用关闭业务类：复用框架 normal_end 完成所有清理"""

    def __init__(self, driver: Driver, job_id=None, **kwargs):
        self.driver = driver
        self.job_id = job_id

    def run_flow(self):
        self.test_case_4()
        pass

    def test_case_4(self):
        self.driver.smart_swipe(direction='DOWN', degree='MIDDLE', duration=1000)

    def test_case_3(self):
        b64_screenshot = self.driver.take_screenshot()
        upload_image('测试', b64_screenshot, self.job_id)



    def test_case_2(self):
        self.driver.tap_first_found_button(
            buttons=[
                ('open_video_app_a', "icon"),
                ('open_video_app_b', "icon"),
                ('watch_on_tiktok_bottom', "icon"),
                ('open_tiktok', "icon"),
                ('open_live_app', "icon"),
                ('watch_now', "icon"),
                # ("live_button", "icon")
            ],
            roi=(0, 0, self.driver.screen_width, int(self.driver.screen_height * 0.2)),
            intent=("进入直播Tab", "Enter LIVE tab"),
            # critical=True,
            threshold=0.6
        )

    def test_case_1(self):
        success, matched_image = self.driver.tap_first_found_image(image_names=[
            'open_video_app_a',
            'open_video_app_b',
            'watch_on_tiktok_bottom',
            'open_tiktok',
            'open_live_app',
            'watch_now',
        ],
            critical=True,
            intent=("点击跳转打开应用", "Click to open the app"),
            sift_min_matches=20,
            ratio_threshold=0.6,
            min_inlier_ratio=0.6,
        )


# ==============================================================
# 程序入口
# ==============================================================
if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser(description='通用应用关闭（使用框架原有清理流程）')
    parser.add_argument('-j', '--job_id', dest='job_id', type=str, default=None, help='任务 ID')
    parser.add_argument('-u', '--appium_url', dest='appium_url', type=str, default=None, help='Appium 服务器地址')
    parser.add_argument('-d', '--deviceName', dest='deviceName', type=str, default=None, help='设备名称')
    parser.add_argument('-s', '--systemPort', dest='systemPort', type=str, default=None, help='系统端口')
    parser.add_argument('-a', '--adbPort', dest='adbPort', type=str, default=None, help='ADB 端口')
    parser.add_argument('-p', '--platformName', dest='platformName', type=str, default=None, help='平台名称')
    parser.add_argument('-ver', '--platformVersion', dest='platformVersion', type=str, default=None, help='平台版本')
    parser.add_argument('-v', '--variables', dest='variables', type=str, default='{}', help='Variables')
    parser.add_argument('-accountId', '--accountId', dest='accountId', type=str, default=None, help='Account ID')

    args = parser.parse_args()

    # 1. 初始化环境
    device = Device(device_name=args.deviceName, adb_port=args.adbPort)
    desired_caps = {
        "platformName": "Android",
        "platformVersion": args.platformVersion,
        "deviceName": args.deviceName,
        "udid": args.deviceName,
        "automationName": "UiAutomator2",
        # "appPackage": "com.android.settings",
        "appActivity": ".Settings",
        "noReset": True,
        "fullReset": False,
        "autoLaunch": False,  # 不启动，只做关闭
        "systemPort": args.systemPort,
        "adbPort": args.adbPort,
        "newCommandTimeout": 60,
        "skipDeviceInitialization": True,
        "skipUnlock": True,
        "autoGrantPermissions": True,
        "disableWindowAnimation": True,
        "uiautomator2ServerLaunchTimeout": 300000,
    }

    task_name = "Test Temp"

    # 2. 创建 Driver
    driver = Driver(
        device=device, appium_url=args.appium_url, job_id=args.job_id,
        desired_caps=desired_caps, app_name="tiktok", app_version="1.0.0",
        task_name=task_name,
        # keep_alive=False,  # 关闭 App 不需要保活
    )

    # 3. 实例化业务类
    close_bot = TestSuite(
        driver=driver,
        **vars(args),
    )

    # 4. 交给引擎运行
    # keep_app_alive=False：normal_end 会执行 HOME / APP_SWITCH swipe / clear_tabs / disconnect
    # TaskRunner(driver=driver, keep_alive=False).run(
    #     task_func=close_bot.run_flow,
    #     task_name=task_name,
    #     max_retries=0,
    # )

    TaskRunner(driver=driver).run(
        task_func=close_bot.run_flow,
        task_name=task_name,
        max_retries=0,
    )
