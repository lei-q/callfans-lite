"""
Facebook Reel Publisher - 基于新框架的 Facebook Reel 发布脚本

业务逻辑参考 fb_post_publisher 与 ins_reel_publisher，适配 sma_autoui 的
Driver/TaskRunner 架构：
    - 打开创建入口并进入 Reel 选片页
    - 从相册选择视频（只取视频格，图片格子是封面，不参与 Reel）
    - 在编辑页设置视频封面（封面 = 素材目录里最新上传的图片）
    - 填写描述并发布
    - 发布后进作品页：分享复制链接 → 补发第一条评论（截图留证）
    - 清理素材文件
"""
import sys
import os
from dataclasses import dataclass, field

from appium.webdriver.common.appiumby import AppiumBy
from appium.webdriver.extensions.android.nativekey import AndroidKey

sys.path.append(os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))

from sma_autoui.engine import TaskRunner
from sma_autoui.driver import Driver, Device
from sma_autoui.common import logger, register_task_name
from sma_autoui.platform import Platform
from sma_autoui.config.script_args import BaseScriptArgs, add_dataclass_arguments, build_params
from sma_autoui.platform.fb import FacebookLoginChecker
from sma_autoui.platform.common.post_process import cleanup_media_files, fetch_new_post_link
from sma_autoui.platform.common.media_cover import prepare_video_cover


@dataclass
class FacebookReelPublisherParams(BaseScriptArgs):
    """Facebook Reel 发布脚本业务参数"""
    folder_name: str = field(default="Movies", metadata={"help": "文件夹名称"})
    images_nums: int = field(default=1, metadata={
        "help": "素材数量（含封面；单条 Reel 只发 1 个视频）"})
    text: str = field(default='', metadata={"help": "Reel 描述内容"})
    with_video_cover: int = field(default=0, metadata={
        "help": "视频封面设置（素材顺序：视频在前、封面最后上传；开启后素材目录第一个文件即封面，"
                "需 images_nums≥2）",
        "choices": {0: "关闭", 1: "开启"},
    })
    first_comment: str = field(default="", metadata={"help": "第一条评论内容（为空不发）"})
    file: str = field(default='{}', metadata={"help": "文件信息(JSON)"})


class FacebookReelPublisher:
    """业务类：Facebook Reel 发布器"""

    # 本脚本产出的业务列：框架只管公共列，这些列在脚本里注册一次
    KEY_RESULT_FIELDS = [
        {"key": "content", "label": "正文", "type": "text"},
        {"key": "source_url", "label": "链接", "type": "url"},
    ]

    # 封面页文案候选（不同版本/语言差异较大，逐个尝试）
    COVER_ENTRY_TEXTS = ("Cover", "Edit cover", "Select cover", "封面", "编辑封面")
    COVER_GALLERY_TEXTS = ("Add from camera roll", "Select from gallery",
                           "Upload from device", "从相册选择", "相册")
    COVER_CONFIRM_TEXTS = ("Done", "Save", "Next", "完成", "保存", "下一步")
    COVER_GRID_LOCATORS = [
        (AppiumBy.XPATH, '(//android.widget.GridView//android.widget.ImageView)[1]'),
        (AppiumBy.XPATH, '(//android.widget.GridView//android.view.ViewGroup)[1]'),
    ]

    def __init__(self, driver: Driver, **kwargs):
        self.params = build_params(FacebookReelPublisherParams, kwargs)
        self.driver = driver
        self.job_id = self.params.job_id  # 关联外部任务调度系统，用于日志追踪与数据上报
        self.account_id = self.params.account_id
        self.login_checker = FacebookLoginChecker(driver, account_id=self.account_id)

        # 业务参数
        self.folder_name = self.params.folder_name
        self.images_nums = self.params.images_nums
        self.text = self.params.text
        self.file = self.params.file
        self.with_video_cover = self.params.with_video_cover != 0
        self.first_comment = self.params.first_comment
        self.cover_file = None          # 封面文件（目录最新图片）
        self.source_url = ""            # 作品链接（唯一链，发布后复制解析）

    # ================================================================
    #  准备 Reel 创建页
    # ================================================================
    def _open_reel_creation(self):
        """打开创建入口 → 进入 Reel 选片页"""
        with self.driver.step("进入 Reel 创建", "Open Reel creation"):
            self.driver.random_wait(3, 5)

            create_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Create, Double tap to create a new post, story, or reel"]'),
                    (AppiumBy.XPATH, '//*[contains(@content-desc,"Double tap to create a new post")]'),
                ],
                timeout=10,
                intent=("点击创建按钮", "Click create button"),
                critical=True,
            ).element
            create_btn.click()
            logger.info("已点击创建按钮", "Clicked create button")
            self.driver.random_wait(2, 4)

            reel_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Reel"]'),
                ],
                timeout=8,
                intent=("进入 Reel 创建", "Enter Reel creation"),
                critical=True,
            ).element
            reel_btn.click()
            logger.info("已进入 Reel 创建页", "Entered Reel creation")
            self.driver.random_wait(4, 7)

    # ================================================================
    #  选择视频
    # ================================================================
    def _select_video(self):
        """从相册选择视频（Reel 只发 1 个视频；封面是图片，不进这里）"""
        with self.driver.step("选择视频", "Select video"):
            # 有相册下拉就切到指定文件夹，没有则直接用当前列表
            gallery = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Spinner[contains(@content-desc,"Gallery")]'),
                ],
                timeout=3,
                intent=("点击 Gallery 下拉框", "Click Gallery dropdown"),
            )
            if gallery.found:
                gallery.element.click()
                self.driver.random_wait(2, 3)
                folder = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH,
                         f'//android.view.ViewGroup[contains(@content-desc, "{self.folder_name}")]'),
                        (AppiumBy.XPATH, f'//*[@text="{self.folder_name}"]'),
                    ],
                    timeout=5,
                    intent=(f"选择文件夹: {self.folder_name}", f"Select folder: {self.folder_name}"),
                )
                if folder.found:
                    folder.element.click()
                    logger.info("已选择文件夹: {}", "Selected folder: {}", self.folder_name)
                    self.driver.random_wait(2, 4)


            # 相册格子是 ViewGroup，content-desc 形如
            # "Create reel with 'xxx', Video, 4 mins in Jan 20, 2026, 00:12, 12 seconds"
            cells = self.driver.find_element(
                find_all=True,
                locators=[
                    (AppiumBy.XPATH,
                     '//android.view.ViewGroup[@content-desc and '
                     'contains(@content-desc,"Create reel with") and '
                     'contains(@content-desc,"Video")]'),
                    (AppiumBy.XPATH,
                     '//android.view.ViewGroup[contains(@content-desc,"Create reel with")]'),
                ],
                timeout=8,
                intent=("查找相册视频", "Find gallery videos"),
                critical=True,
            ).elements
            if not cells:
                logger.warning("相册列表为空，无法继续", "Gallery is empty; cannot continue")
                return
            logger.info("相册共 {} 个视频，选中第 1 个（封面开关{}）",
                        "Gallery has {} video(s), picking #1 (cover {})",
                        len(cells), "开启" if self.cover_file else "关闭")
            cells[0].click()
            self.driver.random_wait(2, 4)

            next_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.view.ViewGroup[@content-desc="Next"]'),
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Next"]'),
                    (AppiumBy.XPATH, '//*[contains(@content-desc,"Next")]'),
                ],
                timeout=8,
                intent=("点击 Next 进入编辑页", "Click Next to edit"),
                critical=True,
            ).element
            next_btn.click()
            logger.info("已点击 Next", "Clicked Next")
            self.driver.random_wait(5, 10)

        self.driver.record(("上传素材", "uploading media"),
                           subject=self.text[:20] or "Reel",
                           result=("已选择视频素材", "Video selected"))

    # ================================================================
    #  视频封面
    # ================================================================
    def _prepare_video_cover(self):
        """封面开关开启时读素材目录校验，确定封面文件。

        素材顺序约定：视频先上传、封面最后上传，封面另行在编辑页从相册图片选取。
        校验不通过只告警，按普通发布继续（详见 media_cover.prepare_video_cover）。
        """
        if not self.with_video_cover:
            return

        cover, _ = prepare_video_cover(self.driver, self.folder_name, self.images_nums)
        if cover is None:
            return
        self.cover_file = cover
        logger.info("封面模式：封面文件 {}", "Cover mode: cover file {}", cover["name"])

    def _set_video_cover(self):
        """编辑页设置视频封面：封面入口 → 相册 → 第 1 格（封面）→ 确认。

        失败只告警不阻断发布（按钮文案与格子 id 随版本变化）。
        """
        if not self.cover_file:
            return
        name = self.cover_file["name"]

        def texts_xpath(texts):
            return ([(AppiumBy.XPATH, f'//*[@text="{t}"]') for t in texts]
                    + [(AppiumBy.XPATH, f'//*[@content-desc="{t}"]') for t in texts])

        with self.driver.step("设置视频封面", "Set Video Cover"):
            try:
                entry = self.driver.find_element(
                    locators=texts_xpath(self.COVER_ENTRY_TEXTS),
                    timeout=5,
                    intent=("打开封面设置", "Open cover settings"),
                )
                if not entry.found:
                    logger.warning("未找到封面入口，跳过封面设置", "Cover entry not found; skip")
                    return
                entry.element.click()
                self.driver.random_wait(2, 4)

                gallery = self.driver.find_element(
                    locators=texts_xpath(self.COVER_GALLERY_TEXTS),
                    timeout=4,
                    intent=("进入封面相册", "Open cover album"),
                )
                if gallery.found:
                    gallery.element.click()
                    self.driver.random_wait(2, 4)

                first = self.driver.find_element(
                    locators=self.COVER_GRID_LOCATORS,
                    timeout=5,
                    intent=(f"选择封面 {name}", "Select cover file"),
                )
                if not first.found:
                    logger.warning("封面相册未找到可选图片，跳过封面设置",
                                   "No selectable cover found; skip")
                    return
                first.element.click()
                self.driver.random_wait(1, 3)

                confirm = self.driver.find_element(
                    locators=texts_xpath(self.COVER_CONFIRM_TEXTS),
                    timeout=4,
                    intent=("确认封面", "Confirm cover"),
                )
                if confirm.found:
                    confirm.element.click()
                    self.driver.random_wait(2, 4)
                logger.info("已设置视频封面: {}", "Video cover set: {}", name)
            except Exception as e:
                logger.warning("设置视频封面失败（不影响发布）: {}",
                               "Failed to set video cover (publish continues): {}", e)

    # ================================================================
    #  描述 / 发布
    # ================================================================
    def _goto_compose_page(self):
        """编辑页 → 描述页（有 Next 就点一次；已在描述页则直接继续）。"""
        with self.driver.step("进入描述页", "Go to compose page"):
            next_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.view.ViewGroup[@content-desc="Next"]'),
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Next"]'),
                ],
                timeout=4,
                intent=("点击 Next 进入描述页", "Click Next to compose page"),
            )
            if next_btn.found:
                next_btn.element.click()
                logger.info("已点击 Next", "Clicked Next")
                self.driver.random_wait(3, 5)

    def _input_text(self):
        """填写 Reel 描述"""
        with self.driver.step("填写描述", "Fill description"):
            text_input = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH,
                     '//android.widget.AutoCompleteTextView[contains(@content-desc,"Describe your reel")]'),
                    (AppiumBy.CLASS_NAME, 'android.widget.AutoCompleteTextView'),
                    (AppiumBy.XPATH, '//android.widget.EditText'),
                ],
                timeout=8,
                intent=("查找描述输入框", "Find description input"),
                critical=True,
            ).element
            text_input.click()
            self.driver.random_wait(2, 4)
            text_input.send_keys(self.text)
            logger.info("已输入描述: {}", "Description input: {}", self.text[:50])
            self.driver.record(("填写描述", "filling description"),
                               subject=self.text[:20],
                               result=("描述已填入", "Description filled"))
            self.driver.random_wait(2, 4)

            done_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Done"]'),
                    (AppiumBy.XPATH, '//android.widget.Button[contains(@text,"Done")]'),
                ],
                timeout=3,
                intent=("完成描述编辑", "Finish description editing"),
            )
            if done_btn.found:
                done_btn.element.click()
                self.driver.random_wait(1, 3)

    def _publish(self):
        """发布 Reel：描述页点 Share now"""
        with self.driver.step("发布 Reel", "Publish Reel", no_retry_after=True):
            post_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Share now"]'),
                    (AppiumBy.XPATH, '//*[@content-desc="Share now"]'),
                    (AppiumBy.XPATH, '//*[@text="Share now"]'),
                    (AppiumBy.XPATH, '//android.widget.Button[contains(@content-desc,"Post")]'),
                ],
                timeout=10,
                intent=("点击发布按钮", "Click publish button"),
                critical=True,
            ).element
            post_btn.click()
            logger.info("已点击发布按钮", "Clicked publish button")
            self.driver.random_wait(2, 4)

        self.driver.record(("发布作品", "publishing post"),
                           subject=self.text[:20] or "Reel",
                           result=("已提交发布", "Submitted for publishing"))

    # ================================================================
    #  作品链接 / 关键结果
    # ================================================================
    def _open_latest_reel(self) -> bool:
        """发布完成后打开最新作品详情页（失败只告警，返回是否成功）。"""
        with self.driver.step("打开最新作品", "Open newest Reel"):
            try:
                reel_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Reel"]'),
                    ],
                    timeout=8,
                    intent=("打开最新 Reel", "Open newest Reel"),
                )
                if not reel_btn.found:
                    logger.warning("未找到 Reel 作品入口，跳过作品链接与首条评论",
                                   "Reel entry not found; skip link and first comment")
                    return False
                reel_btn.element.click()
                self.driver.random_wait(4, 6)
                return True
            except Exception as e:
                logger.warning("打开最新作品失败（不影响发布结果）: {}",
                               "Failed to open newest Reel (publish unaffected): {}", e)
                return False

    def _copy_post_link(self):
        """作品页分享面板复制链接，解析成唯一链写入 self.source_url。"""
        with self.driver.step("获取作品链接", "Get post link"):
            try:
                share_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Share"]'),
                        (AppiumBy.XPATH, '//android.widget.Button[contains(@content-desc,"Share")]'),
                    ],
                    timeout=8,
                    intent=("点击分享按钮", "Click share button"),
                )
                if not share_btn.found:
                    logger.warning("未找到分享按钮，跳过作品链接",
                                   "Share button not found; skip post link")
                    return
                share_btn.element.click()
                self.driver.random_wait(2, 4)

                copy_link_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Copy link"]'),
                        (AppiumBy.XPATH, '//*[@content-desc="Copy link"]'),
                    ],
                    timeout=8,
                    intent=("点击复制链接按钮", "Click copy link button"),
                )
                if not copy_link_btn.found:
                    logger.warning("未找到复制链接按钮，跳过作品链接",
                                   "Copy link button not found; skip post link")
                    return
                copy_link_btn.element.click()
                self.driver.random_wait(2, 3)

                raw = self.driver.get_clipboard_by_scrcpy()
                logger.info("作品链接(原始): {}", "Post link (raw): {}", raw)
                self.source_url = fetch_new_post_link(self.driver, Platform.FB, text=raw)
                if self.source_url:
                    self.driver.record(("获取作品链接", "getting post link"),
                                       subject=self.text[:20] or "Reel",
                                       result=("已复制并解析作品链接",
                                               "Post link copied and resolved"))
            except Exception as e:
                logger.warning("获取作品链接失败（不影响发布结果）: {}",
                               "Failed to get post link (publish unaffected): {}", e)

        # 分享面板复制后一般自动关闭；仍停留在面板则返回作品页（评论入口在这里）
        panel = self.driver.find_element(
            locators=[(AppiumBy.XPATH, '//*[@content-desc="Copy link"]')],
            timeout=2,
            intent=("检查分享面板", "Check share sheet"),
        )
        if panel.found:
            self.driver.press_keycode(AndroidKey.BACK)
            self.driver.random_wait(2, 3)

    def _write_key_result(self):
        """发布完成（含作品链接）后统一写入关键结果。"""
        try:
            kr = self.driver.key_result
            if not getattr(self, "_key_result_registered", False):
                kr.register_fields(self.KEY_RESULT_FIELDS)
                self._key_result_registered = True
            kr.configure(account_id=self.account_id, action="publish")
            kr.add(action="publish", content=self.text, content_type="视频",
                   source_url=self.source_url, result="发布成功")
        except Exception as e:
            logger.warning("写入关键结果失败: {}", "Failed to write key result: {}", e)

    # ================================================================
    #  首条评论
    # ================================================================
    def _leave_first_comment(self):
        """在作品页补发第一条评论，并截图留证（失败只告警不阻断）。"""
        if not self.first_comment:
            return
        with self.driver.step("发表首条评论", "Leave first comment"):
            try:
                entry = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Add a comment"]'),
                        (AppiumBy.XPATH,
                         '(//android.widget.Button[contains(@content-desc,"comment")])[1]'),
                    ],
                    timeout=8,
                    intent=("打开评论输入", "Open comment box"),
                )
                if entry.found:
                    entry.element.click()
                    self.driver.random_wait(2, 3)

                comment_input = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH,
                         '//android.widget.AutoCompleteTextView[contains(@content-desc,"Write a comment")]'),
                        (AppiumBy.XPATH,
                         '//android.widget.AutoCompleteTextView[contains(@text,"Write a comment")]'),
                    ],
                    timeout=8,
                    intent=("查找评论输入框", "Find comment input"),
                )
                if not comment_input.found:
                    logger.warning("未找到评论输入框，跳过首条评论",
                                   "Comment input not found; skip first comment")
                    return
                comment_input.element.click()
                self.driver.random_wait(2, 3)
                comment_input.element.send_keys(self.first_comment)
                self.driver.random_wait(2, 3)

                send_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Send"]'),
                        (AppiumBy.XPATH, '//android.widget.Button[contains(@content-desc,"Send")]'),
                    ],
                    timeout=5,
                    intent=("发送首条评论", "Send first comment"),
                )
                if send_btn.found:
                    send_btn.element.click()
                else:
                    self.driver.press_keycode(AndroidKey.ENTER)
                self.driver.random_wait(5, 8)
                self.driver.record(("提交首条评论", "submitting first comment"),
                                   subject=self.first_comment[:40],
                                   result=("已发送", "Sent"),
                                   evidence=(f"首评_{self.first_comment[:10]}",
                                             self.driver.take_screenshot()))
            except Exception as e:
                logger.warning("发表首条评论失败（不影响发布结果）: {}",
                               "Failed to leave first comment (publish unaffected): {}", e)

    # ================================================================
    #  主流程
    # ================================================================
    def run_flow(self):
        """Reel 发布主流程"""
        # 检查登录状态并同步到数据库
        self.login_checker.ensure_logged_in()

        # 封面开关：先读目录校验并确定封面（决定选素材时跳过第 1 格）
        self._prepare_video_cover()

        self.driver.record(("开始发布", "starting the publish flow"),
                           subject=("Reel", "Reel"),
                           result=("已进入 Reel 发布流程", "Reel publish flow started"))

        self._open_reel_creation()
        self._select_video()
        self._set_video_cover()
        self._goto_compose_page()
        self._input_text()
        self._publish()

        self.driver.random_wait(30)

        # 作品页：分享复制链接 → 首条评论（失败只告警，不影响发布结果）
        if self._open_latest_reel():
            self._copy_post_link()
            self._leave_first_comment()
        self._write_key_result()

        cleanup_media_files(self.driver, folder_name=self.folder_name)

        logger.info("Facebook Reel 发布流程完成", "Facebook Reel publishing completed")


# ==============================================================
# 程序入口
# ==============================================================
if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser()
    add_dataclass_arguments(parser, FacebookReelPublisherParams)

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
        task_name=register_task_name("Facebook Reel 发布", "Facebook Reel Publisher"),
    )

    publisher = FacebookReelPublisher(driver=driver, **vars(args))
    TaskRunner(driver=driver).run(
        task_func=publisher.run_flow,
    )
