"""
TikTok Post Publisher - Publish posts/videos to TikTok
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
from sma_autoui.common.exceptions import ScriptBlockingError
from sma_autoui.platform import Platform
from sma_autoui.config.script_args import BaseScriptArgs, add_dataclass_arguments, build_params
from sma_autoui.platform.tiktok import TikTokLoginChecker
from sma_autoui.platform.common.post_process import cleanup_media_files, fetch_new_post_link


@dataclass
class TikTokPostPublisherParams(BaseScriptArgs):
    """TikTok 发帖脚本业务参数"""
    folder_name: str = field(default="Movies", metadata={"help": "素材文件夹名"})
    images_nums: int = field(default=1, metadata={"help": "图片/视频数量"})
    text: str = field(default="", metadata={"help": "标题"})
    content: str = field(default="", metadata={"help": "正文"})
    ai_generated_tag: int = field(default=0, metadata={"help": "AI 生成内容标识"})
    is_draft: int = field(default=0, metadata={
        "help": "是否保存草稿",
        "choices": {0: "发布", 1: "草稿"},
    })
    with_video_cover: int = field(default=0, metadata={
        "help": "视频封面设置（素材顺序：视频在前、封面最后上传；开启后素材目录第一个文件即封面，"
                "需 images_nums≥2，发布时跳过该封面）",
        "choices": {0: "关闭", 1: "开启"},
    })
    shop_link_keywords: str = field(default="", metadata={"help": "商品链接关键词"})
    file: str = field(default="", metadata={"help": "素材文件信息（保留参数）"})
    first_comment: str = field(default="", metadata={"help": "第一条评论内容"})


class TikTokPostPublisher:
    """Business class: TikTok post publisher (video/image with title, content, product links)"""

    # 本脚本产出的业务列：框架只管公共列，这些列在脚本里注册一次
    KEY_RESULT_FIELDS = [
        {"key": "title", "label": "标题", "type": "text"},
        {"key": "content", "label": "正文", "type": "text"},
        {"key": "source_url", "label": "链接", "type": "url"},
    ]

    def __init__(self, driver: Driver, **kwargs):
        self.params = build_params(TikTokPostPublisherParams, kwargs)
        self.driver = driver
        self.job_id = self.params.job_id  # 关联外部任务调度系统，用于日志追踪与数据上报
        self.account_id = self.params.account_id
        self.login_checker = TikTokLoginChecker(driver, account_id=self.account_id)

        # Business parameters
        self.folder_name = self.params.folder_name
        self.images_nums = self.params.images_nums
        self.text = self.params.text  # Title
        self.content = self.params.content  # Content
        self.is_draft = self.params.is_draft != 0
        self.with_video_cover = self.params.with_video_cover != 0
        self.cover_file = None  # 封面文件（目录最新图片）
        self._select_start = 0  # 相册起始格：开启封面时跳过第 1 格
        self._select_nums = self.images_nums
        self.shop_link_keywords = self.params.shop_link_keywords
        self.ai_generated_tag = self.params.ai_generated_tag
        self.first_comment = self.params.first_comment
        self.source_url = ""

    def _prepare_post(self):
        """Prepare to post - click create and upload buttons"""
        with self.driver.step("准备发帖", "Prepare Post"):
            self.driver.random_wait(2, 5)
            # Swipe up to dismiss reminder
            self.driver.smart_swipe(direction='UP', degree='MIDDLE', duration=500)

            # Click create button
            # 不同 TikTok 版本底部「创建」入口的节点类型不同：老版本是
            # android.widget.Button，新版本（2026-12 新批次设备实测）是
            # android.widget.FrameLayout，content-desc="Create"、
            # resource-id=com.zhiliaoapp.musically:id/nj1。
            # 不限定节点 class，避免新版本定位不到（ElementNotFoundError）。
            create_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//*[@content-desc="Create"]'),
                    (AppiumBy.XPATH, '//*[@resource-id="com.zhiliaoapp.musically:id/nj1"]'),
                    (AppiumBy.ACCESSIBILITY_ID, 'Create'),
                ],
                timeout=5,
                intent=("点击创建按钮", "Click create button"),
                critical=True,
            ).element
            create_btn.click()
            self.driver.random_wait(2, 5)

            # Handle permission popup
            perm_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH,
                     '//android.widget.Button[@resource-id="com.android.permissioncontroller:id/permission_allow_foreground_only_button"]')
                ],
                timeout=10,
                intent=("处理权限弹窗", "Handle permission popup")
            ).element
            if perm_btn:
                perm_btn.click()
                self.driver.random_wait(1, 3)

            # Click upload button
            upload_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ID, 'com.zhiliaoapp.musically:id/ce9'),
                    (AppiumBy.XPATH, '//android.widget.FrameLayout[@resource-id="com.zhiliaoapp.musically:id/ce9"]'),
                    (AppiumBy.XPATH, '//android.widget.FrameLayout[@resource-id="com.zhiliaoapp.musically:id/cpa"]')
                ],
                timeout=5,
                intent=("点击上传按钮", "Click upload button"),
                critical=True,
            ).element
            upload_btn.click()
            self.driver.random_wait(1, 3)

    def _select_files(self):
        """Select files from folder"""
        with self.driver.step("选择文件", "Select Files"):
            # Click "Recents" button
            recents_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '(//android.widget.TextView[@text="Recents"])')
                ],
                timeout=5,
                intent=("点击Recents按钮", "Click Recents button"),
                critical=True,
            ).element
            recents_btn.click()
            self.driver.random_wait(3)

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

            # 查找下一步按钮，如果没显示，说明select multiple按钮没有点击
            next_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[contains(@text, "Next")]')
                ],
                timeout=3,
                intent=("查找下一步按钮", "Find Next button"),
            )

            if not next_btn.found:
                # 点击选择 multiple按钮
                self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.TextView[contains(@text, "Select multiple")]')
                    ],
                    timeout=3,
                    intent=("点击选择 multiple", "Click Select multiple"),
                    critical=True,
                ).element.click()

            # Select files（开启封面时跳过相册第 1 格：那是最后上传的封面）
            for i in range(self._select_start, self._select_start + self._select_nums):
                if self.images_nums > 1:
                    file_btn = self.driver.find_element(
                        locators=[
                            (AppiumBy.ANDROID_UIAUTOMATOR,
                             f'new UiSelector().resourceId("com.zhiliaoapp.musically:id/h9v").instance({i})'),
                            (AppiumBy.ANDROID_UIAUTOMATOR,
                             f'new UiSelector().resourceId("com.zhiliaoapp.musically:id/k80").instance({i})')
                        ],
                        timeout=3,
                        intent=(f"选择第{i}个文件", f"Select file #{i}"),
                        critical=True,
                    ).element
                else:
                    file_btn = self.driver.find_element(
                        locators=[
                            (AppiumBy.ANDROID_UIAUTOMATOR,
                             'new UiSelector().resourceId("com.zhiliaoapp.musically:id/h9v")'),
                            (AppiumBy.ANDROID_UIAUTOMATOR,
                             'new UiSelector().resourceId("com.zhiliaoapp.musically:id/h9v").instance(0)'),
                            (AppiumBy.ANDROID_UIAUTOMATOR,
                             'new UiSelector().resourceId("com.zhiliaoapp.musically:id/k80")'),
                            (AppiumBy.ANDROID_UIAUTOMATOR,
                             'new UiSelector().resourceId("com.zhiliaoapp.musically:id/k80").instance(0)')
                        ],
                        timeout=3,
                        intent=("选择文件", "Select file"),
                        critical=True,
                    ).element

                file_btn.click()
                self.driver.random_wait(1, 3)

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

            # Skip music selection if has shop link
            # if self.shop_link_keywords:
            no_music_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().resourceId("com.zhiliaoapp.musically:id/d83")'),
                    (AppiumBy.XPATH, '//android.widget.ImageView[@content-desc="Close"]'),
                    (AppiumBy.ID, 'com.zhiliaoapp.musically:id/dll')
                ],
                timeout=5,
                intent=("跳过音乐选择", "Skip music selection")
            ).element
            if no_music_btn:
                no_music_btn.click()

            # Click Next again
            next_btn2 = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.TextView[@text="Next"]')
                ],
                timeout=3,
                intent=("再次点击下一步", "Click Next again"),
                critical=True,
            ).element
            next_btn2.click()
            self.driver.random_wait(1, 3)

    # 封面页文案候选（不同版本/语言差异较大，逐个尝试）
    COVER_ENTRY_TEXTS = ("Edit cover",)
    COVER_GALLERY_TEXTS = ("Add",)
    COVER_GRID_LOCATORS = [
        (AppiumBy.XPATH, '(//androidx.recyclerview.widget.RecyclerView/android.widget.FrameLayout)[1]'),
    ]
    COVER_CONFIRM_TEXTS = ("Save",)
    # 媒体类型后缀：与框架 device.media_kind 口径一致（本脚本内联，避免依赖新框架模块）
    COVER_IMAGE_SUFFIXES = (".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".heic", ".heif")
    COVER_VIDEO_SUFFIXES = (".mp4", ".mov", ".mkv", ".avi", ".3gp", ".3g2", ".webm", ".m4v")

    @classmethod
    def _cover_media_kind(cls, name):
        lower = (name or "").lower()
        if lower.endswith(cls.COVER_IMAGE_SUFFIXES):
            return "image"
        if lower.endswith(cls.COVER_VIDEO_SUFFIXES):
            return "video"
        return ""

    def _list_media_files(self, folder_name):
        """用 adb shell ls -lt 读素材目录，按 mtime 倒序返回 [{name, kind, size}]。

        只依赖旧框架已有的 ``driver.device.adb.execute``，不调用新增的
        ``device.list_media_files`` / ``media_cover`` 模块。
        """
        device_dir = "/sdcard/{}".format(folder_name)
        try:
            out = self.driver.device.adb.execute(
                'shell ls -lt "{}"'.format(device_dir),
                timeout=20, allow_failure=True,
            )
        except Exception as e:
            logger.warning("读取素材目录异常: {}", "Failed to list media dir: {}", e)
            return []
        files = []
        for line in (out or "").splitlines():
            line = line.strip()
            if not line.startswith("-"):
                continue
            parts = line.split()
            if len(parts) < 6:
                continue
            name = parts[-1]
            kind = self._cover_media_kind(name)
            if not kind:
                continue
            try:
                size = int(parts[4])
            except ValueError:
                size = 0
            files.append({"name": name, "kind": kind, "size": size})
        return files

    def _prepare_video_cover(self):
        """读素材目录校验，确定封面文件并跳过相册第 1 格。

        素材顺序约定：视频先上传、封面最后上传，相册按时间倒序，第 1 格即封面。
        校验不通过（素材不足 / 目录无图片 / 目录无视频）只告警，按普通发布继续。
        """
        self._select_start, self._select_nums = 0, self.images_nums
        if not self.with_video_cover:
            return

        files = self._list_media_files(self.folder_name)
        if not files:
            logger.warning("素材目录为空或读取失败，跳过封面设置",
                           "Media dir empty or unreadable; skip cover")
            return
        logger.info("素材目录共 {} 个文件: {}", "Media dir has {} file(s): {}",
                    len(files),
                    ", ".join("{}[{}]".format(f["name"], f["kind"] or "?") for f in files[:10]))
        if len(files) < max(self.images_nums, 1):
            logger.warning("目录文件数 {} 少于 images_nums={}，可能素材未上传完整",
                           "Dir has {} file(s) < images_nums={}; material may be incomplete",
                           len(files), self.images_nums)
        if self.images_nums < 2:
            logger.warning("images_nums={} 小于 2，没有多余文件可作封面，跳过封面设置",
                           "images_nums={} < 2, no extra file for cover; skip",
                           self.images_nums)
            return
        if not any(f["kind"] == "video" for f in files):
            logger.warning("素材目录内没有视频，封面仅对视频生效，本次跳过封面设置",
                           "No video in media dir; skip cover")
            return

        if files[0]["kind"] == "image":
            cover = files[0]
        else:
            cover = next((f for f in files if f["kind"] == "image"), None)
            logger.warning("目录第一个文件不是图片（{}，类型 {}），按上传顺序应由封面占用首位；"
                           "改用第一个图片文件作封面",
                           "First file is not image ({} / {}); falling back to first image",
                           files[0]["name"], files[0]["kind"] or "?")
        if cover is None:
            logger.warning("目录内没有图片文件，无法设置封面",
                           "No image file in dir; cannot set cover")
            return
        logger.info("本次封面: {}（{}，目录第 {} 位）",
                    "Cover file: {} ({} , position {})",
                    cover["name"], cover["kind"], files.index(cover) + 1)

        self.cover_file = cover
        self._select_start = 1
        self._select_nums = max(self.images_nums - 1, 1)
        logger.info("封面模式：跳过相册第 1 格（{}），发布选中第 {}~{} 格共 {} 个素材",
                    "Cover mode: skip gallery cell #1 ({}), select cells {}~{} ({} file(s))",
                    cover["name"], self._select_start + 1,
                    self._select_start + self._select_nums, self._select_nums)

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
            entry = self.driver.find_element(
                locators=texts_xpath(self.COVER_ENTRY_TEXTS),
                timeout=5,
                intent=("打开封面设置", "Open cover settings"),
                critical=True,
            )
            entry.element.click()
            self.driver.random_wait(2, 4)

            gallery = self.driver.find_element(
                locators=texts_xpath(self.COVER_GALLERY_TEXTS),
                timeout=4,
                intent=("进入封面相册", "Open cover album"),
                critical=True,
            )
            gallery.element.click()
            self.driver.random_wait(2, 4)

            # 选择相册文件夹
            with self.driver.step("选择文件", "Select Files"):
                # Click "Recents" button
                recents_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '(//android.widget.TextView[@text="Recents"])')
                    ],
                    timeout=5,
                    intent=("点击Recents按钮", "Click Recents button"),
                    critical=True,
                ).element
                recents_btn.click()
                self.driver.random_wait(3)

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

            first = self.driver.find_element(
                locators=self.COVER_GRID_LOCATORS,
                timeout=5,
                intent=(f"选择封面 {name}", "Select cover file"),
                critical=True,
            )

            first.element.click()
            self.driver.random_wait(1, 3)

            confirm = self.driver.find_element(
                locators=texts_xpath(self.COVER_CONFIRM_TEXTS),
                timeout=4,
                intent=("确认封面", "Confirm cover"),
                critical=True
            )
            confirm.element.click()
            self.driver.random_wait(2, 4)
            logger.info("已设置视频封面: {}", "Video cover set: {}", name)

    def _publish_post(self):
        """Publish post - fill title, content, product links"""
        with self.driver.step("发布帖子", "Publish Post"):

            # Add product link if provided
            if self.shop_link_keywords:
                self._add_product_link()

            # AI-generated content declaration
            if self.ai_generated_tag:
                self._set_ai_generated_content()

            # Input title
            if self.text:
                with self.driver.step("输入标题", "Input Title"):
                    title_input = self.driver.find_element(
                        locators=[
                            (AppiumBy.XPATH, '//android.widget.EditText[contains(@text,"title")]')
                        ],
                        timeout=3,
                        intent=("输入标题", "Input title"),
                    ).element
                    if title_input:
                        title_input.click()
                        self.driver.random_wait(3, 6)
                        title_input.send_keys(self.text)
                        logger.info("发送标题成功", "Title sent successfully")

            # Input content
            with self.driver.step("输入内容", "Input Content"):
                content_input = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.EditText'),
                    ],
                    timeout=3,
                    intent=("查找内容编辑框", "Input content"),
                    critical=True,
                ).element
                content_input.click()
                self.driver.random_wait(3, 6)
                content_input.send_keys(self.content)
                logger.info("发送内容成功", "Content sent successfully")
                self.driver.random_wait(2, 4)

            # Save draft or publish
            if self.is_draft:
                with self.driver.step("保存草稿", "Save Draft"):
                    self.driver.press_keycode(AndroidKey.BACK)
                    self.driver.random_wait(3)

                    draft_btn = self.driver.find_element(
                        locators=[
                            (AppiumBy.XPATH, '//android.widget.Button[@text="Drafts"]')
                        ],
                        timeout=3,
                        intent=("点击存草稿按钮", "Click Drafts button"),
                        critical=True,
                    ).element
                    draft_btn.click()
            else:
                with self.driver.step("发布操作", "Click Post Button",
                                      no_retry_after=True):
                    publish_btn = self.driver.find_element(
                        locators=[
                            (AppiumBy.XPATH, '//android.widget.Button[@text="Post"]')
                        ],
                        timeout=3,
                        intent=("点击发布按钮", "Click Post button"),
                        critical=True,
                    ).element
                    publish_btn.click()

    def _add_product_link(self):
        """Add product link to post"""
        with self.driver.step("添加商品链接", "Add Product Link"):
            link_shop_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ACCESSIBILITY_ID, 'Add link'),
                    (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().text("Products and more")'),
                    (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().descriptionContains("link")')
                ],
                timeout=10,
                intent=("点击添加商品链接按钮", "Click Add product link button"),
            ).element
            if link_shop_btn:
                link_shop_btn.click()
                self.driver.random_wait(3)

            # Select third product position
            shop = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().text("Product")')
                ],
                timeout=5,
                intent=("选择商品位置", "Select product position"),
            ).element
            if shop:
                shop.click()
                self.driver.random_wait(3)

            # Search product
            search_products = self.driver.find_element(
                locators=[
                    (AppiumBy.CLASS_NAME, 'android.widget.EditText')
                ],
                timeout=3,
                intent=("搜索商品", "Search products"),
            ).element
            if search_products:
                search_products.click()
                self.driver.random_wait(3)
                search_products.send_keys(self.shop_link_keywords)
                self.driver.press_keycode(AndroidKey.ENTER)
                self.driver.random_wait(9)

            # Click Add button
            add_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '(//android.view.ViewGroup[contains(@content-desc,"Add")])[1]')
                ],
                timeout=3,
                intent=("点击添加按钮", "Click Add button"),
            ).element
            if add_btn:
                add_btn.click()
                self.driver.random_wait(7)

            add_confirm = self.driver.find_image(
                templates=["add_product_btn"],
                intent=("二次确认添加按钮", "double Click Add button"),
            )
            if not add_confirm.found:
                add_confirm = self.driver.find_ocr(
                    texts=["Add product"],
                    intent=("二次确认添加按钮", "double Click Add button"),
                )
            if add_confirm.found:
                self.driver.tap_by_adb(*add_confirm.point)
                logger.info("查找到二次确认添加按钮", "find double add button")

            # Back
            self.driver.press_keycode(AndroidKey.BACK)
            self.driver.random_wait(3)

            # Click add anchor button
            add_anchor_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.view.ViewGroup[contains(@content-desc,"edit_anchor_add_button")]')
                ],
                timeout=5,
                intent=("点击添加锚点按钮", "Click add anchor button"),
            ).element
            if add_anchor_btn:
                add_anchor_btn.click()
                self.driver.random_wait(3)

            # Click Agree button
            agree_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[contains(@text,"Agree")]')
                ],
                timeout=3,
                intent=("点击同意按钮", "Click Agree button"),
            ).element
            if agree_btn:
                agree_btn.click()

    def _set_ai_generated_content(self):
        """Set AI-generated content declaration"""
        with self.driver.step("设置AI生成内容声明", "Set AI-Generated Content Declaration"):
            more_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().text("More options")')
                ],
                timeout=3,
                intent=("点击更多选项", "Click More options"),
                critical=True,
            ).element
            more_btn.click()
            self.driver.random_wait(1, 2)

            ai_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().text("AI-generated content")')
                ],
                timeout=3,
                intent=("点击AI生成内容选项", "Click AI-generated content option"),
                critical=True,
            ).element
            ai_btn.click()
            self.driver.random_wait(1, 2)

            turn_on_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@text="Turn on"]')
                ],
                timeout=3,
                intent=("点击Turn on按钮", "Click Turn on button")
            ).element
            if turn_on_btn:
                turn_on_btn.click()
                logger.info("已开启AI生成内容声明", "AI-generated content declaration enabled")
                self.driver.random_wait(1, 2)

            self.driver.random_wait(2, 4)
            self.driver.press_keycode(AndroidKey.BACK)
            self.driver.random_wait(2, 4)

    def _get_post_link(self):
        """Get the published post link"""
        with self.driver.step("获取作品链接", "Get Post Link"):

            if self.is_draft:
                return
            share_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[contains(@content-desc,"Share video")]'),
                    (AppiumBy.XPATH, '//android.widget.LinearLayout[contains(@content-desc,"Share video")]')
                ],
                timeout=3,
                intent=("点击分享按钮", "Click share button"),
                critical=True,
            ).element

            share_btn.click()
            self.driver.random_wait(3)

            copy_link = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Copy link"]'),
                    (AppiumBy.XPATH, '//*[@content-desc="Copy link"]'),
                    (AppiumBy.XPATH, '//*[@text="Copy link"]')
                ],
                timeout=3,
                intent=("点击复制链接", "Click copy link"),
                critical=True,
            ).element

            copy_link.click()
            self.driver.random_wait(3)

            post_link = self.driver.get_clipboard_by_scrcpy()
            logger.info(f"帖子短链接(原始): {post_link}", f"Post short link (raw): {post_link}")

            # 提取 → 短链转长链 → 唯一链（跨平台公共）；解析成功即提交互动监控
            self.source_url = fetch_new_post_link(self.driver, Platform.TIKTOK, text=post_link)
            self.driver.record(("获取作品链接", "getting post link"),
                               subject=self.text or self.content,
                               result=("已复制并解析作品链接",
                                       "Post link copied and resolved"))

    def _leave_comment(self, first_comment: str):
        """Leave comment on the post"""
        # first commit

        with self.driver.step("发表评论", "Post Comment"):
            # Find and click comment button
            comment_button = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().resourceId("com.zhiliaoapp.musically:id/e9b")'),
                    (AppiumBy.XPATH, '//android.widget.Button[contains(@content-desc,"comments")]'),
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Read or add comments. Add 1st comments"]'),
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Read or add comments. 1 comments"]'),
                    (AppiumBy.XPATH, '//android.widget.Button[contains(@content-desc,"add comments")]'),
                ],
                timeout=5,
                intent=("点击评论按钮", "Click comment button"),
                critical=True,
            ).element

            comment_button.click()
            logger.info("成功点击评论按钮", "Successfully clicked comment button")
            self.driver.random_wait(2)

            # Find comment input box
            comment_edit = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.EditText[@resource-id="com.zhiliaoapp.musically:id/dpj"]'),
                    (AppiumBy.XPATH, '//android.widget.EditText')
                ],
                timeout=5,
                intent=("点击评论输入框", "Click comment input box"),
                critical=True,
            ).element

            comment_edit.click()
            self.driver.random_wait(2)

            comment_edit = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.EditText')
                ],
                timeout=5,
                intent=("输入评论内容", "Input comment text"),
                critical=True,
            ).element

            comment_edit.send_keys(first_comment)
            self.driver.random_wait(2)

            # Find submit button
            submit_button = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR,
                     'new UiSelector().resourceId("com.zhiliaoapp.musically:id/ccq")'),
                    (AppiumBy.ANDROID_UIAUTOMATOR,
                     'new UiSelector().resourceId("com.zhiliaoapp.musically:id/cnp")')
                ],
                timeout=5,
                intent=("点击发送按钮", "Click submit button"),
                critical=True,
            ).element

            submit_button.click()
            self.driver.random_wait(10)

            self.driver.record(("提交评论", "submitting comment"),
                               subject=first_comment[:40],
                               result=("已发送", "Sent"),
                               evidence=(f"评论_{first_comment[:10]}",
                                         self.driver.take_screenshot()))
            # 返回
            self.driver.press_keycode(AndroidKey.BACK)

    def run_flow(self):
        """Main business flow"""
        # 检查登录状态并同步到数据库
        self.login_checker.ensure_logged_in()

        # 封面开关：先读目录校验并确定封面（决定选素材时跳过第 1 格）
        self._prepare_video_cover()

        self.driver.record(("上传素材", "uploading media"),
                           subject=self.text or self.content,
                           result=(f"从 {self.folder_name} 选择 {self._select_nums} 个文件",
                                   f"Selected {self._select_nums} files from {self.folder_name}"))

        # Prepare post
        self._prepare_post()

        # Select files
        self._select_files()

        # 视频封面（编辑页设置，需在填写正文前）
        self._set_video_cover()

        # Publish post
        self._publish_post()
        self.driver.record(("发布作品", "publishing post"),
                           subject=self.text or self.content,
                           result=(("已保存为草稿", "Saved as draft")
                                   if self.is_draft
                                   else ("已点击发布，等待上传完成",
                                         "Publish clicked, waiting for upload to finish")))

        # 检查是否正在上传
        with self.driver.step("检查是否正在上传", "Check if uploading"):
            self.driver.find_element(
                locators=[
                    (AppiumBy.ACCESSIBILITY_ID, 'Profile'),
                ],
                timeout=30,
                intent=("上传中会从提交页回到-个人主页", "Check profile button"),
                critical=True,
                recovery_attempts=4
            ).element

        # Wait for publishing
        self.driver.random_wait(300)

        if self.first_comment:
            self._leave_comment(self.first_comment)
            self.driver.random_wait(8)

        # Get post link
        self._get_post_link()

        if not self.is_draft:
            try:
                kr = self.driver.key_result
                if not getattr(self, "_key_result_registered", False):
                    kr.register_fields(self.KEY_RESULT_FIELDS)
                    self._key_result_registered = True
                kr.configure(account_id=self.account_id, action="publish")
                kr.add(action="publish", title=self.text, content=self.content,
                       content_type="视频", source_url=self.source_url, result="发布成功")
            except Exception as e:
                logger.warning("写入关键结果失败: {}", "Failed to write key result: {}", e)

        # Clean up files
        cleanup_media_files(self.driver, folder_name=self.folder_name)

        logger.info("发帖任务完成", "Post publishing task completed")


# ==============================================================
# Program entry
# ==============================================================
if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser()
    add_dataclass_arguments(parser, TikTokPostPublisherParams)

    args = parser.parse_args()

    package_info = (Platform.TIKTOK.package, Platform.TIKTOK.activity)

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
                    task_name=register_task_name("TikTok 作品发布", "TikTok Post Publisher"))
    publisher = TikTokPostPublisher(
        driver=driver,
        **vars(args)
    )

    TaskRunner(driver=driver).run(
        task_func=publisher.run_flow
    )
