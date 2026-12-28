"""
Instagram Reel 发布脚本 - 基于新框架重构
参考旧脚本: script/old/发布Reel帖_INS.py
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
from sma_autoui.platform.ins import INSLoginChecker
from sma_autoui.platform.common.post_process import cleanup_media_files, fetch_new_post_link
from sma_autoui.platform.common.media_cover import prepare_video_cover


@dataclass
class INSReelPublisherParams(BaseScriptArgs):
    """Instagram Reel 发布脚本业务参数"""
    folder_name: str = field(default="Movies", metadata={"help": "文件夹名称"})
    images_nums: int = field(default=1, metadata={"help": "图片/视频数量"})
    text: str = field(default="", metadata={"help": "描述内容"})
    with_video_cover: int = field(default=0, metadata={
        "help": "视频封面设置（素材顺序：视频在前、封面最后上传；开启后素材目录第一个文件即封面，"
                "需 images_nums≥2，发布时跳过该封面）",
        "choices": {0: "关闭", 1: "开启"},
    })
    first_comment: str = field(default="", metadata={"help": "第一条评论内容（为空不发）"})
    file: str = field(default='{}', metadata={"help": "文件信息"})


class INSReelPublisher:
    """业务类：Instagram Reel 发布器"""

    # 本脚本产出的业务列：框架只管公共列，这些列在脚本里注册一次
    KEY_RESULT_FIELDS = [
        {"key": "content", "label": "正文", "type": "text"},
        {"key": "source_url", "label": "链接", "type": "url"},
    ]

    def __init__(self, driver: Driver, **kwargs):
        self.params = build_params(INSReelPublisherParams, kwargs)
        self.driver = driver
        self.job_id = self.params.job_id  # 关联外部任务调度系统，用于日志追踪与数据上报
        self.account_id = self.params.account_id
        self.login_checker = INSLoginChecker(driver, account_id=self.account_id)

        # 业务参数
        self.folder_name = self.params.folder_name
        self.images_nums = self.params.images_nums
        self.text = self.params.text
        self.first_comment = self.params.first_comment
        self.file = self.params.file
        self.with_video_cover = self.params.with_video_cover != 0
        self.cover_file = None  # 封面文件（目录最新图片）
        self.source_url = ""  # 作品链接（唯一链，发布后复制解析）
        self._select_start = 0  # 相册起始格（0 基）：开启封面时跳过第 1 格
        self._select_nums = self.images_nums

    def _open_reel_creation(self):
        """打开 Reel 创建页面"""
        with self.driver.step("进入home页", "Enter home page"):
            home_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.FrameLayout[@content-desc="Home"]'),
                ],
                timeout=5,
                intent=("进入home页", "Enter home page"),
                critical=True,
            ).element
            home_btn.click()
            self.driver.random_wait(3)
        with self.driver.step("打开 Reel 创建页面", "Open Reel creation page"):
            # 点击 + 号按钮
            add_post_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH,
                     '//android.widget.LinearLayout[@resource-id='
                     '"com.instagram.android:id/action_bar_buttons_container_left"]'
                     '/android.widget.ImageView'),
                ],
                timeout=5,
                intent=("点击新建帖子按钮", "Click add post button"),
                critical=True,
            ).element
            add_post_btn.click()
            self.driver.random_wait(3, 8)

            # 点击 Reel 选项
            cam_dest_clips = self.driver.find_element(
                locators=[
                    (AppiumBy.ID, 'com.instagram.android:id/cam_dest_clips'),
                ],
                timeout=5,
                intent=("点击 Reel 选项", "Click Reel option"),
                critical=True,
            ).element
            cam_dest_clips.click()
            self.driver.random_wait(3, 8)

    def _select_media(self):
        """选择媒体文件"""
        with self.driver.step(f"选择 {self._select_nums} 个媒体文件", f"Select {self._select_nums} media files"):
            # # 打开相册入口
            # gallery_preview_button = self.driver.smart_find(
            #     locators=[
            #         (AppiumBy.ID, 'com.instagram.android:id/gallery_preview_button'),
            #     ],
            #     timeout=5,
            #     intent=("点击相册预览按钮", "Click gallery preview button"),
            #     critical=True,
            # )
            # if gallery_preview_button:
            #     gallery_preview_button.click()
            # 点击多选按钮

            multi_select_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH,
                     '//android.widget.TextView[@text="Select"]'),
                ],
                timeout=5,
                intent=("点击多选按钮", "Click multi-select button"),
                critical=True,
            ).element
            multi_select_btn.click()
            self.driver.random_wait(2, 4)

            # 逐个选择图片/视频（开启封面时从第 2 格开始，第 1 格是封面）
            for n in range(self._select_start, self._select_start + self._select_nums):
                # 前面多一个开启摄像头的ViewGroup
                image_element = self.driver.find_element(
                    locators=[
                        (
                            AppiumBy.XPATH,
                            f'//androidx.recyclerview.widget.RecyclerView[@resource-id="com.instagram.android:id/gallery_recycler_view"]'
                            f'/android.view.ViewGroup[{n + 2}]'
                        ),
                        (AppiumBy.XPATH,
                         f'//android.widget.GridView[@resource-id="com.instagram.android:id/gallery_recycler_view"]'
                         f'/android.view.ViewGroup[{n + 2}]'),
                    ],
                    timeout=5,
                    intent=(f"选择第 {n + 1} 个媒体", f"Select media #{n + 1}"),
                    critical=True,
                ).element
                image_element.click()
                self.driver.random_wait(3, 5)
                logger.info(f"已选择第 {n + 1} 个媒体文件", f"Media #{n + 1} selected")
        self.driver.record(("上传素材", "uploading media"),
                           subject=self.text[:20] or (f"{self._select_nums} 个媒体文件",
                                                      f"{self._select_nums} media files"),
                           result=(f"已选择 {self._select_nums} 个媒体文件",
                                   f"{self._select_nums} media files selected"))

    def _prepare_video_cover(self):
        """读素材目录校验，确定封面文件并跳过相册第 1 格。

        素材顺序约定：视频先上传、封面最后上传，相册按时间倒序，第 1 格即封面。
        校验不通过（素材不足 / 目录无图片 / 目录无视频）只告警，按普通发布继续。
        """
        self._select_start, self._select_nums = 0, self.images_nums
        if not self.with_video_cover:
            return

        cover, _ = prepare_video_cover(self.driver, self.folder_name, self.images_nums)
        if cover is None:
            return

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

        with (self.driver.step("设置视频封面", "Set Video Cover")):
            entry = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH,
                     '//android.widget.LinearLayout[@resource-id="com.instagram.android:id/clip_thumbnail_layout"]'),
                    (AppiumBy.XPATH, '//android.widget.TextView[@text="Edit cover"]')
                ],
                timeout=5,
                intent=("打开封面设置", "Open cover settings"),
                critical=True,
            )
            entry.element.click()
            self.driver.random_wait(2, 4)
            add_from_gallery = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR,
                     'new UiSelector().resourceId("com.instagram.android:id/add_from_gallery")'),
                ],
                timeout=4,
                intent=("进入封面相册", "Open cover album"),
                critical=True,
            ).element
            add_from_gallery.click()
            self.driver.random_wait(4)

            first = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH,
                     '//android.widget.ImageView[@resource-id="com.instagram.android:id/gallery_image"][1]'),
                    (AppiumBy.XPATH,
                     '//android.widget.GridView[@resource-id="com.instagram.android:id/gallery_recycler_view"]/android.view.ViewGroup[1]'),
                ],
                timeout=5,
                intent=(f"选择封面 {name}", "Select cover file"),
                critical=True,
            )
            first.element.click()
            self.driver.random_wait(1, 3)

            confirm = self.driver.find_element(
                locators=[(AppiumBy.XPATH, '//android.widget.Button[@content-desc="Done"]')],
                timeout=4,
                intent=("确认封面", "Confirm cover"),
                critical=True,
            )
            confirm.element.click()
            self.driver.random_wait(2, 4)
            logger.info("已设置视频封面: {}", "Video cover set: {}", name)

    def _open_latest_post(self) -> bool:
        """进入个人主页并打开最新作品（失败只告警，返回是否成功）。"""
        with self.driver.step("打开最新作品", "Open newest post"):
            try:
                profile_tab = self.driver.find_element(
                    locators=[
                        (AppiumBy.ID, 'com.instagram.android:id/profile_tab'),
                        (AppiumBy.XPATH, '//android.widget.FrameLayout[@content-desc="Profile"]'),
                    ],
                    timeout=8,
                    intent=("进入个人主页", "Open profile"),
                )
                if not profile_tab.found:
                    logger.warning("未找到个人主页入口，跳过作品链接与首条评论",
                                   "Profile tab not found; skip link and first comment")
                    return False
                profile_tab.element.click()
                self.driver.random_wait(3, 5)

                newest = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH,
                         '(//android.widget.Button[@resource-id='
                         '"com.instagram.android:id/image_button" and contains(@content-desc,"by")])[1]'),
                    ],
                    timeout=8,
                    intent=("打开最新作品", "Open newest post"),
                )
                if not newest.found:
                    logger.warning("未找到最新作品，跳过作品链接与首条评论",
                                   "Newest post not found; skip link and first comment")
                    return False
                newest.element.click()
                self.driver.random_wait(4, 6)
                return True
            except Exception as e:
                logger.warning("打开最新作品失败（不影响发布结果）: {}",
                               "Failed to open newest post (publish unaffected): {}", e)
                return False

    def _copy_post_link(self):
        """分享面板复制作品链接，解析成唯一链写入 self.source_url。"""
        with self.driver.step("获取作品链接", "Get post link"):
            try:
                more_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.ID, 'com.instagram.android:id/row_feed_button_share'),
                    ],
                    timeout=5,
                    intent=("点击分享按钮", "Click share button"),
                )
                if more_btn.found:
                    more_btn.element.click()
                    self.driver.random_wait(2, 3)

                copy_link_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.ImageView[@content-desc="Copy link"]'),
                        (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Copy link"]'),
                    ],
                    timeout=5,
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
                self.source_url = fetch_new_post_link(self.driver, Platform.INS, text=raw)
                if self.source_url:
                    self.driver.record(("获取作品链接", "getting post link"),
                                       subject=self.text[:20] or "Reel",
                                       result=("已复制并解析作品链接",
                                               "Post link copied and resolved"))
            except Exception as e:
                logger.warning("获取作品链接失败（不影响发布结果）: {}",
                               "Failed to get post link (publish unaffected): {}", e)

        # 关闭分享面板，回到作品页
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

    def _leave_first_comment(self):
        """在已打开的作品页补发第一条评论（失败只告警不阻断）。"""
        if not self.first_comment:
            return
        with self.driver.step("发表首条评论", "Leave first comment"):
            try:
                comment_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Comment"]'),
                        (AppiumBy.XPATH, '//android.widget.ImageView[@content-desc="Comment"]'),
                        (AppiumBy.ANDROID_UIAUTOMATOR,
                         'new UiSelector().resourceId("com.instagram.android:id/row_feed_button_comment")'),
                    ],
                    timeout=5,
                    intent=("点击评论按钮", "Click comment button"),
                )
                if comment_btn.found:
                    comment_btn.element.click()
                    self.driver.random_wait(2, 3)

                # # Reel 需先点占位输入框才能激活编辑器
                # composer = self.driver.find_element(
                #     locators=[
                #         (AppiumBy.XPATH,
                #          '//android.widget.Button[@resource-id='
                #          '"com.instagram.android:id/comment_composer_text_view"]'),
                #     ],
                #     timeout=3,
                #     intent=("激活评论输入框", "Activate comment composer"),
                # )
                # if composer.found:
                #     composer.element.click()
                #     self.driver.random_wait(1, 3)

                comment_edit = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH,
                         '//android.widget.AutoCompleteTextView[@resource-id='
                         '"com.instagram.android:id/layout_comment_thread_edittext"]'),
                        (AppiumBy.XPATH, '//android.widget.EditText'),
                    ],
                    timeout=5,
                    intent=("查找评论输入框", "Find comment input"),
                )
                if not comment_edit.found:
                    logger.warning("未找到评论输入框，跳过首条评论",
                                   "Comment input not found; skip first comment")
                    return
                comment_edit.element.send_keys(self.first_comment)
                self.driver.random_wait(2, 3)

                submit_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.ImageView[@content-desc="Post"]'),
                        (AppiumBy.ANDROID_UIAUTOMATOR,
                         'new UiSelector().resourceId('
                         '"com.instagram.android:id/layout_comment_thread_post_button_icon")'),
                    ],
                    timeout=5,
                    intent=("提交首条评论", "Submit first comment"),
                )
                if submit_btn.found:
                    submit_btn.element.click()
                    self.driver.random_wait(5, 8)
                else:
                    logger.warning("未找到评论发送按钮，可能未发送成功",
                                   "Comment send button not found; may not be sent")
                self.driver.record(("提交首条评论", "submitting first comment"),
                                   subject=self.first_comment[:40],
                                   result=("已发送", "Sent"),
                                   evidence=(f"首评_{self.first_comment[:10]}",
                                             self.driver.take_screenshot()))
            except Exception as e:
                logger.warning("发表首条评论失败（不影响发布结果）: {}",
                               "Failed to leave first comment (publish unaffected): {}", e)

    def _confirm_and_proceed(self):
        """确认选择并进入编辑页面"""
        with self.driver.step("确认选择并进入编辑页", "Confirm and proceed to edit page"):
            # 点击 Next 按钮
            next_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Next"]'),
                    (AppiumBy.XPATH, '//android.widget.LinearLayout[@content-desc="Next"]'),
                ],
                timeout=5,
                intent=("点击 Next 按钮", "Click Next button"),
                critical=True,
            ).element
            next_btn.click()
            self.driver.random_wait(3, 5)

            # 多图时需要再次点击 Next
            if self.images_nums > 1 and not self.with_video_cover:
                second_next = self.driver.find_element(
                    locators=[
                        (AppiumBy.ANDROID_UIAUTOMATOR,
                         'new UiSelector().resourceId('
                         '"com.instagram.android:id/primary_footer_text_button")'),
                    ],
                    timeout=5,
                    intent=("点击第二个 Next 按钮", "Click second Next button"),
                    critical=True,
                ).element
                second_next.click()
                self.driver.random_wait(3, 5)

            self.driver.smart_swipe('UP', 'MIDDLE', )
            self.driver.random_wait(5)
            # 点击进入编辑页面
            edit_next_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ID, 'com.instagram.android:id/auxiliary_button'),
                    (AppiumBy.XPATH, '//android.widget.TextView[@text="Next"]'),
                    (AppiumBy.XPATH, '//android.widget.Button[@text="Next"]'),
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Next"]'),
                    (AppiumBy.XPATH,
                     '//android.widget.FrameLayout[@resource-id="com.instagram.android:id/drawer_next_button_layout"]'),
                    (AppiumBy.XPATH,
                     '//android.widget.LinearLayout[@resource-id="com.instagram.android:id/drawer_next_button_container"]'),
                    (AppiumBy.ANDROID_UIAUTOMATOR,
                     'new UiSelector().resourceId('
                     '"com.instagram.android:id/clips_right_action_button")'),
                    (AppiumBy.ANDROID_UIAUTOMATOR,
                     'new UiSelector().resourceId('
                     '"com.instagram.android:id/creation_next_button")'),
                ],
                timeout=5,
                intent=("点击下一步，进入编辑页面", "Click next to enter edit page"),
                critical=True,
            ).element
            edit_next_btn.click()
            self.driver.random_wait(2, 4)

    # def _set_download_privacy(self):
    #     """设置下载和分享权限"""
    #     with self.driver.step("设置下载权限", "Set download privacy"):
    #         privacy_btn = self.driver.smart_find(
    #             locators=[
    #                 (AppiumBy.ANDROID_UIAUTOMATOR,
    #                  'new UiSelector().resourceId('
    #                  '"com.instagram.android:id/clips_download_privacy_nux_button")'),
    #             ],
    #             timeout=3,
    #             intent=("设置下载和分享权限", "Set download and share permission"),
    #             critical=False,
    #         )
    #         if privacy_btn:
    #             privacy_btn.click()
    #             self.driver.random_wait(2)
    #             logger.info("已设置下载和分享权限", "Download privacy set")

    def _fill_caption(self):
        """填写描述内容"""
        with self.driver.step("填写描述内容", "Fill caption"):
            if not self.text:
                logger.debug("未提供描述内容，跳过", "No caption text, skip")
                return

            caption_input = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH,
                     '//android.widget.AutoCompleteTextView[@resource-id='
                     '"com.instagram.android:id/caption_input_text_view"]'),
                ],
                timeout=5,
                intent=("查找描述输入框", "Find caption input field"),
                critical=True,
            ).element
            caption_input.click()
            self.driver.random_wait(1)

            # 再次查找输入框并输入
            caption_input = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH,
                     '//android.widget.AutoCompleteTextView[@resource-id='
                     '"com.instagram.android:id/caption_input_text_view"]'),
                ],
                timeout=5,
                intent=("输入描述内容", "Enter caption text"),
                critical=True,
            ).element
            caption_input.send_keys(self.text)
            logger.info("描述内容已填写", "Caption filled")
            self.driver.record(("填写描述", "filling the description"), subject=self.text[:20],
                               result=("描述已填入", "Description filled"))
            self.driver.random_wait(3, 5)

    def _submit_post(self):
        """提交发布"""
        with self.driver.step("提交发布", "Submit post", no_retry_after=True):
            # 点击 OK 按钮
            ok_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR,
                     'new UiSelector().resourceId('
                     '"com.instagram.android:id/action_bar_button_text")'),
                    (AppiumBy.ANDROID_UIAUTOMATOR,
                     'new UiSelector().resourceId('
                     '"com.instagram.android:id/next_button_textview")'),
                ],
                timeout=5,
                intent=("点击 OK 按钮", "Click OK button"),
                critical=True,
            ).element
            ok_btn.click()
            self.driver.random_wait(3, 5)

            # 点击 Share 按钮发布
            share_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR,
                     'new UiSelector().resourceId('
                     '"com.instagram.android:id/share_button")'),
                    (AppiumBy.ANDROID_UIAUTOMATOR,
                     'new UiSelector().resourceId('
                     '"com.instagram.android:id/clips_nux_sheet_share_button")'),
                    (AppiumBy.ANDROID_UIAUTOMATOR,
                     'new UiSelector().resourceId('
                     '"com.instagram.android:id/share_footer_button")'),
                ],
                timeout=5,
                intent=("点击 Share 发布按钮", "Click Share button"),
            ).element
            if share_btn:
                share_btn.click()
                logger.info("已点击 Share 发布按钮", "Share button clicked")
                # 帖子已提交，重跑会重复发布：锁死整体重试
                # self.driver.lock_retries("提交发布")

            # 等待发布完成
            logger.info("等待发布完成...", "Waiting for publishing to complete...")
            self.driver.record(
                ("发布作品", "publishing post"),
                subject=self.text[:20] or (f"{self.images_nums} 个媒体文件",
                                           f"{self.images_nums} media files"),
                result=("已提交发布", "Submitted for publishing"))

    def run_flow(self):
        """主流程"""

        # 步骤 2: 检查登录状态
        self.login_checker.ensure_logged_in()

        # 封面开关：先读目录校验并确定封面（决定选素材时跳过第 1 格）
        self._prepare_video_cover()

        self.driver.record(("开始发布", "starting the publish flow"),
                           subject=(f"Reel（{self._select_nums}个媒体）",
                                    f"reel ({self._select_nums} media)"),
                           result=("已进入发布流程", "Publish flow started"))

        # 步骤 3: 打开 Reel 创建页面
        self._open_reel_creation()

        # 步骤 4: 选择媒体文件
        self._select_media()

        # 步骤 5: 确认并进入编辑页
        self._confirm_and_proceed()

        # 步骤 6: 视频封面（编辑页设置，需在填写描述前）
        self._set_video_cover()

        # 步骤 7: 填写描述内容
        self._fill_caption()

        # 步骤 8: 提交发布
        self._submit_post()

        self.driver.random_wait(60, 100)

        with self.driver.step("检查是否正在上传", "Check if uploading"):
            self.driver.find_element(
                locators=[
                    (AppiumBy.ID, 'com.instagram.android:id/profile_tab'),
                    (AppiumBy.XPATH, '//android.widget.FrameLayout[@content-desc="Profile"]'),
                ],
                timeout=30,
                intent=("上传中会从提交页回到-个人主页", "Check profile button"),
                critical=True,
            ).element

        # 作品链接 + 首条评论（都基于「个人主页最新作品」页面）
        if self._open_latest_post():
            self._copy_post_link()
            self._leave_first_comment()

        # 关键结果（正文 + 作品链接）统一在拿到链接后写入
        self._write_key_result()

        # 步骤 9: 清理临时文件
        cleanup_media_files(self.driver, folder_name=self.folder_name)

        # 返回首页
        self.driver.press_keycode(AndroidKey.HOME)
        self.driver.random_wait(2)

        logger.info("Instagram Reel 发布任务完成", "Instagram Reel publishing completed")


# ==============================================================
# 程序入口
# ==============================================================
if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser()
    add_dataclass_arguments(parser, INSReelPublisherParams)

    args = parser.parse_args()

    package_info = (Platform.INS.package, Platform.INS.activity)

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
        app_name=Platform.INS.app_name,
        app_version="1.0.0",
        task_name=register_task_name("Instagram Reel 发布", "INS Reel Publisher"),
    )

    publisher = INSReelPublisher(driver=driver, **vars(args))
    TaskRunner(driver=driver).run(
        task_func=publisher.run_flow,
    )
