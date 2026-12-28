"""
TikTok Profile Editor - Modify Name and Bio

Features:
    - Modify display name
    - Modify bio (personal introduction)
    - Auto handle popups and permissions
"""
import sys
import os
from dataclasses import dataclass, field
from appium.webdriver.common.appiumby import AppiumBy

sys.path.append(os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))

from sma_autoui.engine import TaskRunner
from sma_autoui.driver import Driver, Device
from sma_autoui.common import logger, register_task_name
from sma_autoui.common.exceptions import AccountNotLoggedInError, ScriptBlockingError
from sma_autoui.platform import Platform
from sma_autoui.config.script_args import BaseScriptArgs, add_dataclass_arguments, build_params
from sma_autoui.platform.tiktok import TikTokLoginChecker


@dataclass
class TikTokProfileEditorParams(BaseScriptArgs):
    """TikTok 个人信息修改脚本业务参数"""
    text: str = field(default="", metadata={"help": "显示名称"})
    bio: str = field(default="", metadata={"help": "个人简介"})
    folder_name: str = field(default="Movies", metadata={"help": "头像素材文件夹名"})
    images_nums: int = field(default=1, metadata={"help": "头像图片数量"})
    file: str = field(default="", metadata={"help": "素材文件信息（保留参数）"})


class TikTokProfileEditor:
    """Business class: TikTok profile modification (Name and Bio)"""

    def __init__(self, driver: Driver, **kwargs):
        self.params = build_params(TikTokProfileEditorParams, kwargs)
        self.driver = driver
        self.job_id = self.params.job_id  # 关联外部任务调度系统，用于日志追踪与数据上报
        self.account_id = self.params.account_id
        self.login_checker = TikTokLoginChecker(driver, account_id=self.account_id)
        self.folder_name = self.params.folder_name
        self.images_nums = self.params.images_nums
        # Business parameters
        self.name = self.params.text
        self.bio = self.params.bio

    def _edit_avatar(self):
        """Edit profile avatar
        
        Steps:
            1. Click on avatar to open edit menu
            2. Select "Upload photo"
            3. Choose files using _select_files
            4. Click Save to confirm
        """
        with self.driver.step("修改头像", "Edit Avatar"):
            # 点击头像
            avatar = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.ImageView[@content-desc="Camera"]'),
                    (AppiumBy.XPATH, '//android.widget.ImageView[@content-desc="Header image"]'),
                    (AppiumBy.XPATH, '//android.widget.Button[@text="Edit photo or Avatar"]'),
                ],
                timeout=5,
                intent=("点击头像", "Click avatar"),
                critical=True,
            ).element
            avatar.click()
            self.driver.random_wait(3)

            # 点击 Upload photo
            upload_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Upload photo"]'),
                    (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().text("Upload photo")'),
                ],
                timeout=10,
                intent=("点击 Upload photo", "Click Upload photo"),
                critical=True,
            ).element
            upload_btn.click()
            self.driver.random_wait(1, 2)

            # 选择图片
            self._select_files()
            self.driver.random_wait(2, 4)

            save_and_post_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@text="Save & post"]'),
                ],
                timeout=10,
                intent=("点击 Save 按钮", "Click Save button"),
            ).element
            if save_and_post_btn:
                checkbox = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.CheckBox'),
                    ],
                    timeout=10,
                    intent=("点击 Save 按钮", "Click Save button"),
                    critical=True
                ).element
                checkbox.click()

            # 点击 Save 按钮
            save_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@text="Save"]'),
                ],
                timeout=10,
                intent=("点击 Save 按钮", "Click Save button"),
                critical=True,
            ).element
            if save_btn:
                save_btn.click()
            self.driver.random_wait(20)

            logger.info("Avatar 修改成功", "Avatar updated successfully")

    PROFILE_TAB_LOCATORS = [
        (AppiumBy.XPATH, '//*[@content-desc="Profile"]'),
        (AppiumBy.XPATH, '//android.widget.FrameLayout[@content-desc="Profile"]'),
        (AppiumBy.XPATH, '//*[@resource-id="com.zhiliaoapp.musically:id/nj6"]'),
    ]
    EDIT_BUTTON_LOCATORS = [
        (AppiumBy.XPATH, '//*[@text="Edit"]'),
        (AppiumBy.XPATH, '//*[@text="Edit profile"]'),
        (AppiumBy.XPATH, '//*[@content-desc="Edit profile"]'),
        (AppiumBy.XPATH, '//*[@content-desc="Edit"]'),
        (AppiumBy.XPATH, '//*[contains(@text,"Edit profile")]'),
    ]
    AVATAR_IMAGE_SUFFIXES = (".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".heic", ".heif")

    def _fast_login_precheck(self):
        """登录快速预检：8 秒、关闭自愈；未登录立即抛 AccountNotLoggedInError（不再等 30s×多轮）。"""
        res = self.driver.find_element(
            locators=[
                (AppiumBy.XPATH, '//*[contains(@content-desc,"Profile")]'),
                (AppiumBy.ACCESSIBILITY_ID, 'Profile'),
            ],
            timeout=8,
            intent=("登录快速预检", "Fast login precheck"),
            critical=False,
            ai_recovery=False,
        )
        if not res or not res.found:
            logger.error("登录快速预检失败：未找到 Profile 入口，判定账号未登录",
                         "Fast login precheck failed: Profile entry not found, treat as not logged in")
            raise AccountNotLoggedInError(
                f"TikTok 账号未登录(快速预检) [account_id={self.account_id}]"
            )

    def _check_avatar_media_ready(self):
        """选文件前校验 /sdcard/<folder_name> 下确实有头像图片，没有就快速报错。"""
        device_dir = "/sdcard/{}".format(self.folder_name)
        try:
            out = self.driver.device.adb.execute(
                'shell ls "{}"'.format(device_dir), timeout=15, allow_failure=True
            )
        except Exception as e:
            logger.warning("读取素材目录异常: {}", "Failed to list media dir: {}", e)
            out = ""
        names = []
        for line in (out or "").splitlines():
            name = line.strip().split()[-1] if line.strip() else ""
            if name.lower().endswith(self.AVATAR_IMAGE_SUFFIXES):
                names.append(name)
        if not names:
            raise ScriptBlockingError(
                f"素材未到位：{device_dir} 下没有头像图片（请平台重推后再跑）"
            )
        logger.info("素材目录校验通过: {} 个图片，如 {}", "Avatar media ready: {} image(s), e.g. {}",
                    len(names), names[-1])

    def _go_to_profile(self):
        """Navigate to profile page（点击 Profile 后校验个人主页已加载，失败重试）"""
        with self.driver.step("进入个人主页", "Go to Profile"):
            for attempt in range(1, 4):
                profile_tab = self.driver.find_element(
                    locators=self.PROFILE_TAB_LOCATORS,
                    timeout=5,
                    intent=("点击个人主页按钮", "Click profile tab"),
                    critical=True,
                ).element
                profile_tab.click()
                self.driver.random_wait(2, 4)
                loaded = self.driver.find_element(
                    locators=self.EDIT_BUTTON_LOCATORS,
                    timeout=4,
                    intent=("确认个人主页已加载", "Verify profile page loaded"),
                    critical=False,
                    ai_recovery=False,
                )
                if loaded and loaded.found:
                    logger.info("已进入个人主页", "Navigated to profile page")
                    return
                logger.warning("点击个人主页后未进入个人主页，重试 ({}/3)",
                               "Profile page not loaded after tab click, retry ({}/3)", attempt)
            logger.warning("3 次点击个人主页均未确认进入，继续尝试点击编辑按钮",
                           "Profile tab click not confirmed after 3 tries, try edit button anyway")

    def _click_edit_button(self):
        """Click edit profile button"""
        with self.driver.step("点击编辑按钮", "Click Edit Button"):
            edit_btn = self.driver.find_element(
                locators=self.EDIT_BUTTON_LOCATORS,
                timeout=10,
                intent=("点击编辑按钮", "Click edit button"),
                critical=True,
            ).element
            edit_btn.click()
            self.driver.random_wait(8)

    def _edit_name(self, name: str):
        """Edit display name
        
        Args:
            name: New display name
        """
        with self.driver.step(f"修改Name: {name}", f"Edit Name: {name}"):
            name_row = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.TextView[@text="Name"]'),
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Name, Add a name"]'),
                ],
                timeout=5,
                intent=("点击名称输入框", "Click name input field"),
                critical=True
            ).element

            if name_row:
                name_row.click()
                self.driver.random_wait(1)

                name_input = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.EditText'),
                    ],
                    timeout=5,
                    intent=("输入新名称", "Input new name"),
                ).element
                name_input.clear()
                self.driver.random_wait(3)
                name_input.send_keys(name)

                save_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Save"]'),
                        (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().text("Save")')
                    ],
                    timeout=10,
                    intent=("点击保存按钮", "Click save button"),
                ).element
                save_btn.click()
                self.driver.random_wait(2)
                cfm_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.Button[@text="Confirm"]'),
                    ],
                    timeout=10,
                    intent=("点击确认按钮", "Click confirm button"),
                ).element
                if cfm_btn:
                    cfm_btn.click()
                # else:
                #     self.driver.press_keycode(AndroidKey.BACK)

                self.driver.random_wait(2)
                logger.info("Name 修改成功", "Name updated successfully")

    def _edit_bio(self, bio: str):
        """Edit bio (personal introduction)
        
        Args:
            bio: New bio text
        """
        with self.driver.step(f"修改Bio: {bio[:30]}...", f"Edit Bio: {bio[:30]}..."):
            bio_row = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.TextView[@text="Bio"]'),
                ],
                timeout=5,
                intent=("点击简介输入框", "Click bio input field"),
            ).element

            if bio_row:
                bio_row.click()
                self.driver.random_wait(1)

                bio_input = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.EditText'),
                    ],
                    timeout=5,
                    intent=("输入新简介", "Input new bio"),
                    critical=True,
                ).element
                bio_input.clear()
                self.driver.random_wait(3)
                bio_input.send_keys(bio)

                save_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Save"]'),
                        (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().text("Save")')
                    ],
                    timeout=5,
                    intent=("点击保存按钮", "Click save button"),
                    critical=True,
                ).element
                save_btn.click()
                self.driver.random_wait(2)
                cfm_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.Button[@text="Confirm"]'),
                    ],
                    timeout=10,
                    intent=("点击保存按钮", "Click save button"),
                ).element
                if cfm_btn:
                    cfm_btn.click()
                logger.info("Bio 修改成功", "Bio updated successfully")

    def _select_files(self):
        """Select files from folder"""
        with self.driver.step("选择文件", "Select Files"):
            # 前置校验：素材没落到 /sdcard/<folder> 就直接快速报错，不硬撑到 ElementNotFound
            self._check_avatar_media_ready()
            # Click "Recents" button
            recents_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.TextView[@text="Recents"]')
                ],
                timeout=5,
                intent=("点击Recents按钮", "Click Recents button"),
                critical=True,
            ).element
            recents_btn.click()
            self.driver.random_wait(1, 3)

            # Select folder
            folder_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, f'//android.widget.TextView[@text="{self.folder_name}"]')
                ],
                timeout=10,
                intent=(f"选择{self.folder_name}文件夹", f"Select {self.folder_name} folder"),
                critical=True,
            ).element
            folder_btn.click()
            self.driver.random_wait(1, 3)

            # Select files

            file_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH,
                     '//androidx.recyclerview.widget.RecyclerView/android.widget.FrameLayout/android.widget.FrameLayout'),
                ],
                timeout=3,
                intent=("选择文件", "Select file"),
                critical=True,
            ).element

            file_btn.click()

            self.driver.random_wait(3, 6)

            # Click Next
            next_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[contains(@text, "Next")]')
                ],
                timeout=3,
                intent=("点击下一步", "Click Next"),
                critical=True,
            ).element
            next_btn.click()
            self.driver.random_wait(6, 18)

    def run_flow(self):
        """Main business flow"""
        self.driver.record(("修改个人资料", "editing profile"),
                           subject=self.name or self.bio,
                           result=("开始进入个人主页编辑",
                                   "Started opening the profile editor"))

        # 检查登录状态并同步到数据库（先 8 秒快速预检，未登录直接失败，不走 30s+自愈慢路径）
        self._fast_login_precheck()
        self.login_checker.ensure_logged_in()

        # Go to profile
        self._go_to_profile()

        # Click edit button
        self._click_edit_button()

        # Edit avatar first if provided
        if self.images_nums > 0:
            logger.info("修改头像，从 {} 文件夹选择 {} 个文件",
                        "Editing avatar from {} folder, selecting {} file(s)",
                        self.folder_name, self.images_nums)
            self._edit_avatar()
            self.driver.random_wait(2)
            self.driver.record(("修改头像", "changing avatar"),
                               subject=(f"{self.images_nums} 个头像文件",
                                        f"{self.images_nums} avatar files"),
                               result=(f"已选择 {self.images_nums} 个文件",
                                       f"Selected {self.images_nums} files"))

        # Edit bio if provided
        if self.bio:
            logger.info("修改 Bio 为：{}", "Editing Bio to: {}", self.bio)
            self._edit_bio(self.bio)
            self.driver.random_wait(2)

        # 先改bio 在改name
        if self.name:
            logger.info("修改 Name 为：{}", "Editing Name to: {}", self.name)
            self._edit_name(self.name)
            self.driver.random_wait(2)
            self.driver.record(("修改昵称", "changing nickname"), subject=self.name,
                               result=("已填写并保存", "Filled in and saved"))

        self.driver.record(("完成资料修改", "finishing profile edit"),
                           result=("头像、昵称与 Bio 已保存",
                                   "Avatar, nickname and bio saved"))

        logger.info("个人资料修改完成", "Profile editing completed")


# ==============================================================
# Program entry point: Assemble engine and run business class
# ==============================================================
if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser()
    add_dataclass_arguments(parser, TikTokProfileEditorParams)

    args = parser.parse_args()

    package_info = (Platform.TIKTOK.package, Platform.TIKTOK.activity)

    # 1. Initialize environment
    device = Device(device_name=args.deviceName, adb_port=args.adbPort)
    desired_caps = {
        "platformName": "Android",
        "platformVersion": args.platformVersion,
        "deviceName": args.deviceName,
        "udid": args.deviceName,
        "automationName": "UiAutomator2",
        "appPackage": package_info[0],
        "appActivity": package_info[1],
        "noReset": True,  # 不重置 App 数据
        "fullReset": False,  # 完全重置（卸载重装）
        "forceAppLaunch": True,  # 重新启动，确保从指定 Activity 启动
        "systemPort": args.systemPort,
        "adbPort": args.adbPort,
        "newCommandTimeout": 2400,
        "skipDeviceInitialization": True,
        "skipUnlock": True,  # 跳过解锁，节省时间
        "autoGrantPermissions": True,  # 自动授权
        # "ignoreUnimportantViews": True,  # 提升性能:忽略不可见元素，没有文本、没有id和描述的空元素、纯装饰性元素、没有交互功能的元素
        "disableWindowAnimation": True,  # 禁用动画，加速操作
        "uiautomator2ServerLaunchTimeout": 300000,  # 增加超时时间
    }
    driver = Driver(device=device, appium_url=args.appium_url, job_id=args.job_id, desired_caps=desired_caps,
                    app_name=Platform.TIKTOK.app_name, app_version="1.0.0",
                    task_name=register_task_name("TikTok 个人资料修改", "TikTok Profile Editor"))

    # 2. Instantiate business class
    profile_editor = TikTokProfileEditor(
        driver=driver,
        **vars(args)
    )

    # 3. Run with robust engine
    TaskRunner(driver=driver).run(
        task_func=profile_editor.run_flow
    )
