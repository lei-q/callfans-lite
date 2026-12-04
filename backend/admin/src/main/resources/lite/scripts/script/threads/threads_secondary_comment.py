import sys
import os
import time
from dataclasses import dataclass, field

from appium.webdriver.common.appiumby import AppiumBy
from appium.webdriver.extensions.android.nativekey import AndroidKey

sys.path.append(os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))

from sma_autoui.engine import TaskRunner
from sma_autoui.driver import Driver, Device
from sma_autoui.common import logger, register_task_name
from sma_autoui.platform import Platform
from sma_autoui.config.script_args import add_dataclass_arguments
from sma_autoui.platform.threads import ThreadsLoginChecker

from sma_autoui.ai import PersonaAgent
from sma_autoui.base import BaseNurturingParams, NurturingBase


@dataclass
class ThreadsSecondaryCommentParams(BaseNurturingParams):
    """Threads 二级评论脚本业务参数"""
    folder_name: str = field(default="Movies", metadata={"help": "素材文件夹名"})
    images_nums: int = field(default=1, metadata={"help": "图片/视频数量（0 则不带图）"})
    domain: str = field(default="", metadata={"help": "领域名称（AI回复用，为空则不限定领域）"})
    persona: str = field(default="",
                         metadata={"help": "人设设定：影响回复的语言风格，如：热爱科幻电影和手冲咖啡的影迷，语气热情健谈；为空用内置默认人设"})
    comment_goal: str = field(default="",
                              metadata={"help": "评论行为目标设定：二次回复要达成的目的与方向（如延续对话、引导互关），为空则仅受人设约束"})
    use_agent: int = field(default=1, metadata={"help": "是否启用pydantic-ai人设Agent(0/1，未安装库或异常时自动回退文本模型)"})
    agent_memory: int = field(default=0, metadata={"help": "Agent人设记忆是否跨进程持久化(0/1)"})


class ThreadsSecondaryComment(NurturingBase):
    """业务类：Threads 二级评论脚本（衔接评论）

    核心逻辑：
    1. 进入 Activity（通知）页 → 扫描 "Replied to you" 通知条目（去重）
    2. 点入线程详情页 → 读取 原帖内容 + 我的评论 + 对方回复
    3. PersonaAgent
    4. composer 输入 → 可选附加相册图片（folder_name/images_nums）→ 发送
    5. 截图作为该条记录的证据 → 返回 Activity 继续
    """

    PARAMS_CLASS = ThreadsSecondaryCommentParams
    LOGIN_CHECKER_CLASS = ThreadsLoginChecker

    # 内置人设：参数为空时的默认 AI 回复口吻
    DEFAULT_PERSONA = (
        "一个热情、健谈的普通社交媒体用户，喜欢和同好聊生活、影视与旅行话题，"
        "回复语气自然亲切，像朋友间继续聊天，绝不机械或推销"
    )

    # 关键结果业务列（评论类：动作/正文/评论内容/执行结果）
    KEY_RESULT_FIELDS = [
        {"key": "action", "label": "动作", "type": "text"},
        {"key": "content", "label": "正文", "type": "text"},
        {"key": "comment_text", "label": "评论内容", "type": "text"},
        {"key": "result", "label": "执行结果", "type": "text"},
    ]

    def _init_business(self):
        """Threads 二级评论流程与 xhs/tiktok 差异较大，覆盖默认 init"""
        # 业务参数
        self.folder_name = self.params.folder_name
        self.images_nums = self.params.images_nums
        # PersonaAgent 已无 domain 参数：领域折进人设，保留 AI 回复的主题提示
        self.persona = self.params.persona or self.DEFAULT_PERSONA
        if self.params.domain:
            self.persona += "，关注领域：%s" % self.params.domain
        self.comment_goal = self.params.comment_goal
        self.seconds = self.params.run_seconds

        # 状态
        self.view_count = 0
        self.reply_count = 0
        self.skip_count = 0
        # 本局已处理的通知条目 key，防止对同一回复重复二次评论
        self.replied_keys = set()
        self.persona_agent = None
        agent = PersonaAgent(
            persona=self.persona,
            comment_goal=self.comment_goal,
            # account_id=self.account_id,
            # persist_memory=bool(self.params.agent_memory),
        )
        if agent.comment_available:
            self.persona_agent = agent
            logger.info("人设 Agent 已启用: {}", "Persona agent enabled: {}", agent.describe())
        else:
            logger.info("人设评论 Agent 不可用，跳过二次回复", "Persona comment agent unavailable, skip secondary replies")
    # ================================================================
    #  Activity（通知）页
    # ================================================================
    def _goto_activity(self):
        """通过底部心形导航进入 Activity 页"""
        with self.driver.step("进入 Activity 页", "Go to Activity page"):
            # 已在 Activity 页则跳过（存在 All 标签且无底部导航冲突时直接返回）
            activity_title = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.view.View[@content-desc="Activity"]'),
                    (AppiumBy.XPATH, '//*[@text="Activity"]'),
                ],
                timeout=3,
                intent=("检查是否已在 Activity 页", "Check if already on Activity page"),
            ).element
            if activity_title:
                return True

            heart_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ACCESSIBILITY_ID, 'Activity'),
                    (AppiumBy.XPATH, '//android.view.View[@content-desc="Activity"]'),
                    (AppiumBy.XPATH, '//android.widget.FrameLayout[@content-desc="Activity"]'),
                ],
                timeout=5,
                intent=("点击底部心形通知入口", "Click bottom heart (Activity) tab"),
            ).element
            if not heart_btn:
                logger.warning("未找到 Activity 入口", "Activity tab not found")
                return False
            heart_btn.click()
            self.driver.random_wait(3, 6)

            # 确认 All 标签加载
            all_tab = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//*[@text="All"]'),
                    (AppiumBy.XPATH, '//android.view.View[@content-desc="All"]'),
                ],
                timeout=8,
                intent=("确认进入通知列表", "Confirm notification list loaded"),
            ).element
            if not all_tab:
                logger.warning("Activity 页加载异常", "Activity page not loaded properly")
                return False
            return True

    def _scan_reply_notifications(self):
        """扫描 'Replied to you' 通知条目，返回 [(key, element), ...]（已按去重集合过滤）"""
        entries = self.driver.find_element(
            find_all=True,
            locators=[
                (AppiumBy.XPATH, '//*[@text="Replied to you"]'),
                (AppiumBy.XPATH, '//android.view.View[@content-desc="Replied to you"]'),
            ],
            timeout=8,
            intent=("扫描回复通知", "Scan 'Replied to you' notifications"),
        ).elements
        results = []
        for entry in entries:
            try:
                # 通知条目文本 = 用户名 + 回复摘要 + 时间，作为去重 key
                raw = (entry.text or "").strip()
                key = " ".join(raw.split())[:80]
                if not key or key in self.replied_keys:
                    continue
                results.append((key, entry))
            except Exception:
                continue
        return results

    # ================================================================
    #  线程详情页：读取三方上下文
    # ================================================================
    def _read_thread_context(self):
        """读取线程页文本，返回 (post_text, context_text)

        post_text: 原帖内容（feed_post_text）
        context_text: 页面上其余可见文本（含我的评论与对方回复）拼接
        """
        post_text = ""
        post = self.driver.find_element(
            locators=[
                (AppiumBy.XPATH, '//android.view.View[@resource-id="feed_post_text"]'),
            ],
            timeout=8,
            intent=("读取原帖内容", "Read original post text"),
        ).element
        if post:
            try:
                post_text = post.find_element(AppiumBy.CLASS_NAME, 'android.widget.TextView').text or ""
            except Exception:
                post_text = post.text or ""

        # 收集页面上其余文本（评论区：我的评论 + 对方回复）
        context_parts = []
        text_views = self.driver.find_element(
            find_all=True,
            locators=[
                (AppiumBy.CLASS_NAME, 'android.widget.TextView'),
            ],
            timeout=5,
            intent=("读取评论区文本", "Read comment texts"),
        ).elements
        post_norm = " ".join(post_text.split())
        for tv in (text_views or [])[:15]:
            try:
                t = (tv.text or "").strip()
            except Exception:
                continue
            if not t or len(t) < 2:
                continue
            if post_norm and " ".join(t.split()) in post_norm:
                continue
            context_parts.append(t[:200])
            if len(context_parts) >= 6:
                break

        return post_text.strip(), "\n".join(context_parts)

    # ================================================================
    #  AI 生成二次评论
    # ================================================================
    def _generate_reply(self, post_text: str, context_text: str):
        """生成二次评论；评论 Agent 不可用或失败时跳过。

        走 PersonaAgent.generate_comment 的二级回复模式（target_comment）：
        对话上下文（含对方回复）作为回复对象，原帖降为背景参考——
        原帖读取为空（post_text 为空串）时不再放弃生成，只凭对话上下文回复。
        """
        if not self.persona_agent or not self.persona_agent.comment_available:
            return None

        target = ""
        extra = ""
        if context_text:
            target = (
                "Conversation on the post page (including my previous comment and "
                "the other user's reply):\n%s" % context_text
            )
            extra = "Someone replied to my previous comment; respond naturally to the other user's latest reply in the conversation above."
        reply = self.persona_agent.generate_comment(
            post_text, extra_context=extra, target_comment=target)
        if reply and reply.strip():
            return reply.strip()
        logger.info("Agent 未生成有效评论，跳过本次回复",
                    "Agent produced no comment, skip this reply")
        return None

    # ================================================================
    #  composer：输入 + 附图 + 发送
    # ================================================================
    def _attach_images(self):
        """在 composer 中附加相册图片（folder_name 文件夹内前 images_nums 张）"""
        with self.driver.step(f"附加 {self.images_nums} 张图片", f"Attach {self.images_nums} image(s)"):
            # 1. 点击 composer 内的图片/相册按钮
            attach_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ID, 'permalink_inline_composer_photo_button'),
                    (AppiumBy.XPATH, '//android.view.View[@content-desc="Photo"]'),
                    (AppiumBy.XPATH, '//android.view.View[@content-desc="Add photo"]'),
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Photo"]'),
                    (AppiumBy.XPATH, '//android.view.View[@content-desc="Gallery"]'),
                ],
                timeout=5,
                intent=("点击图片附加按钮", "Click attach photo button"),
            ).element
            if not attach_btn:
                logger.warning("未找到图片附加按钮，本次不带图", "Attach button not found, skip image")
                return False
            attach_btn.click()
            self.driver.random_wait(2, 4)

            # 2. 选择素材文件夹（相册文件夹切换器，可能不存在）
            folder = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR, f'new UiSelector().text("{self.folder_name}")'),
                    (AppiumBy.XPATH, f'//*[@text="{self.folder_name}"]'),
                    (AppiumBy.XPATH,
                     f'//android.view.ViewGroup[contains(@content-desc, "{self.folder_name}")]'),
                ],
                timeout=4,
                intent=(f"选择文件夹 {self.folder_name}", f"Select folder {self.folder_name}"),
            ).element
            if folder:
                folder.click()
                self.driver.random_wait(2, 3)

            # 3. 逐张选择图片（Instagram 系相册网格，第 1 张可能默认选中）
            for n in range(self.images_nums):
                if self.driver.expired:
                    break
                image_element = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH,
                         f'//android.widget.GridView[@resource-id='
                         f'"com.instagram.android:id/media_picker_grid_view"]'
                         f'/android.view.ViewGroup[{n + 2}]'),
                        (AppiumBy.XPATH,
                         f'(//android.widget.GridView//android.view.ViewGroup)[{n + 1}]'),
                        (AppiumBy.XPATH,
                         f'(//androidx.recyclerview.widget.RecyclerView//android.view.ViewGroup)[{n + 1}]'),
                    ],
                    timeout=5,
                    intent=(f"选择第 {n + 1} 张图片", f"Select image #{n + 1}"),
                ).element
                if not image_element:
                    logger.warning("未找到第 {} 张图片，停止选图", "Image #{} not found, stop selecting", n + 1)
                    break
                image_element.click()
                self.driver.random_wait(1, 3)
                logger.info("已选择第 {} 张图片", "Image #{} selected", n + 1)

            # 4. 确认（Next/Done，可能不存在）
            confirm_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR,
                     'new UiSelector().resourceId("com.instagram.android:id/next_button_textview")'),
                    (AppiumBy.XPATH, '//android.view.View[@content-desc="Next"]'),
                    (AppiumBy.XPATH, '//*[@text="Next"]'),
                    (AppiumBy.XPATH, '//*[@text="Done"]'),
                ],
                timeout=4,
                intent=("确认图片选择", "Confirm image selection"),
            ).element
            if confirm_btn:
                confirm_btn.click()
                self.driver.random_wait(2, 4)
            return True

    def _post_reply(self, comment: str):
        """
        在 composer 中输入二次评论（可选带图）并发送
        """
        # 定位输入框
        edit_text = self.driver.find_element(
            locators=[
                (AppiumBy.CLASS_NAME, 'android.widget.EditText'),
                (AppiumBy.ID, 'permalink_inline_composer'),
            ],
            timeout=5,
            intent=("定位评论输入框", "Find comment input"),
        ).element
        if not edit_text:
            logger.warning("评论输入框未打开", "Composer not opened")
            self.driver.press_keycode(AndroidKey.BACK)
            self.driver.random_wait(1, 2)
            return False

        # 输入评论
        edit_text.click()
        self.driver.random_wait(1, 2)
        edit_text.send_keys(comment)
        self.driver.random_wait(2, 3)

        # 附加图片（images_nums > 0 时）
        if self.images_nums > 0:
            try:
                self._attach_images()
            except Exception as e:
                logger.warning("附加图片失败，改为纯文本发送: {}",
                               "Attach image failed, sending text only: {}", str(e))
                # 兜底：若停留在相册页，返回 composer
                back_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.view.View[@content-desc="Navigate up"]'),
                        (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Back"]'),
                    ],
                    timeout=2,
                    intent=("返回 composer", "Back to composer"),
                ).element
                if back_btn:
                    back_btn.click()
                    self.driver.random_wait(1, 2)

        # 发送
        submit_btn = self.driver.find_element(
            locators=[
                (AppiumBy.ID, 'permalink_inline_composer_post_button'),
                (AppiumBy.XPATH, '//android.view.View[@content-desc="Post"]'),
                (AppiumBy.XPATH,
                 '//android.view.View[@resource-id="permalink_inline_composer_post_button"]/android.view.View/android.widget.Button'),
            ],
            timeout=5,
            intent=("发送二次评论", "Post secondary comment"),
            critical=True,
        ).element
        submit_btn.click()
        self.driver.random_wait(3, 8)
        return True

    # ================================================================
    #  单条通知处理
    # ================================================================
    def _process_reply_notification(self, key: str, entry):
        """点入一条 'Replied to you' 通知 → 读上下文 → AI 生成 → 发送二次评论"""
        self.view_count += 1
        try:
            entry.click()
        except Exception as e:
            logger.warning("通知条目点击失败: {}", "Notification entry click failed: {}", str(e))
            self.skip_count += 1
            return
        self.driver.random_wait(4, 7)

        # WebView 页面跳过（与 threads_nurturing 一致）
        is_web_ui = self.driver.find_element(
            locators=[
                (AppiumBy.XPATH, '//android.webkit.WebView'),
            ],
            timeout=5,
            intent=("检查是否存在网页", "check web ui"),
        ).element
        if is_web_ui:
            logger.warning("存在网页UI，跳过", "Web UI detected, skip")
            self.driver.press_keycode(AndroidKey.BACK)
            self.driver.random_wait(2, 4)
            self.driver.press_keycode(AndroidKey.BACK)
            self.driver.random_wait(1, 2)
            self.skip_count += 1
            return

        # 读取三方上下文
        post_text, context_text = self._read_thread_context()
        if not post_text and not context_text:
            logger.warning("未读到任何线程文本，跳过", "No thread text found, skip")
            self.driver.press_keycode(AndroidKey.BACK)
            self.driver.random_wait(2, 4)
            self.skip_count += 1
            return

        logger.info("原帖: {}... | 会话上下文: {}...",
                    "Post: {}... | Context: {}...",
                    post_text[:60], context_text[:80].replace("\n", " / "))

        # AI 生成二次评论
        with self.driver.step("AI 生成二次评论", "AI generating secondary comment"):
            comment = self._generate_reply(post_text , context_text)

        if not comment or not comment.strip():
            logger.warning("未生成有效二次评论", "No valid secondary comment generated")
            self.driver.press_keycode(AndroidKey.BACK)
            self.driver.random_wait(2, 4)
            self.skip_count += 1
            return

        comment = comment.strip().strip('"').strip("'")
        logger.info("二次评论（{}字）: {}...", "Secondary comment ({} chars): {}...",
                    len(comment), comment[:50])

        # 发送（可选带图）
        if self._post_reply(comment):
            self.reply_count += 1
            self.replied_keys.add(key)
            b64 = self.driver.take_screenshot()
            self.driver.record(("提交二次评论", "submitting secondary comment"),
                               subject=key[:40], result=("已发送回复", "Reply sent"),
                               evidence=(f"二级评论_{comment[:15]}", b64))
            try:
                kr = self.driver.key_result
                if not getattr(self, "_key_result_registered", False):
                    kr.register_fields(self.KEY_RESULT_FIELDS)
                    self._key_result_registered = True
                kr.configure(account_id=self.account_id, action="comment")
                kr.add(action="comment", content=post_text,
                       comment_text=comment, result="已发送评论")
            except Exception as e:
                logger.warning("写入关键结果失败: {}", "Failed to write key result: {}", e)

        # 返回 Activity 页
        self.driver.press_keycode(AndroidKey.BACK)
        self.driver.random_wait(3, 6)

    # ================================================================
    #  主流程
    # ================================================================
    def run_flow(self):
        """组合业务流"""
        self.login_checker.ensure_logged_in()

        self.driver.record(("开始二级评论", "starting secondary comment"),
                           result=("准备扫描回复通知", "Scanning reply notifications"))

        self.driver.start_deadline(self.seconds)
        idle_rounds = 0
        try:
            with self.driver.step("二级评论（衔接评论）", "Secondary commenting"):
                while True:
                    if self.driver.expired:
                        logger.info("已达到运行时长{}秒", "Reached {} seconds", self.seconds)
                        break

                    if not self._goto_activity():
                        self.driver.random_wait(5, 10)
                        continue

                    notifications = self._scan_reply_notifications()
                    if not notifications:
                        idle_rounds += 1
                        logger.info("暂无新的 'Replied to you' 通知（第{}轮空转）",
                                    "No new 'Replied to you' notifications (idle round {})", idle_rounds)
                        # 空转等待：下拉刷新 + 间歇轮询
                        if idle_rounds % 3 == 0:
                            self.driver.scroll_from_to(0.5, 0.3, 0.5, 0.7, duration=300)
                        self.driver.random_wait(15, 30)
                        continue

                    idle_rounds = 0
                    for key, entry in notifications:
                        if self.driver.expired:
                            break
                        self._process_reply_notification(key, entry)

                    logger.info("二级评论进度: 查看{}条, 回复{}条, 跳过{}条",
                                "Progress: {} viewed, {} replied, {} skipped",
                                self.view_count, self.reply_count, self.skip_count)

                    # 处理完一批后稍作等待再刷新
                    self.driver.random_wait(10, 20)

        except Exception as e:
            logger.error("二级评论流程异常(已查看{}条, 已回复{}条): {}",
                         "Secondary comment error (viewed {}, replied {}): {}",
                         self.view_count, self.reply_count, str(e))
            self.driver.record(("二级评论", "secondary comment"),
                               result=("中断：%s" % str(e)[:60],
                                       "Interrupted: %s" % str(e)[:60]))
            raise

        self.driver.record(("完成二级评论", "finishing nested comment"),
                      result=("查看 %d 条，回复 %d 条"
                              % (self.view_count, self.reply_count),
                              "Viewed %d, replied %d"
                              % (self.view_count, self.reply_count)))
        logger.info("二级评论完成 | 查看:{}, 回复:{}, 跳过:{}",
                    "Done | viewed:{}, replied:{}, skipped:{}",
                    self.view_count, self.reply_count, self.skip_count)


# ==============================================================
# 程序入口
# ==============================================================
if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser()
    add_dataclass_arguments(parser, ThreadsSecondaryCommentParams)

    args = parser.parse_args()

    package_info = (Platform.THREADS.package, Platform.THREADS.activity)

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
                    desired_caps=desired_caps, app_name=Platform.THREADS.app_name, app_version="1.0.0",
                    task_name=register_task_name("Threads 二次评论", "Threads Secondary Comment"))

    secondary_comment = ThreadsSecondaryComment(driver=driver, **vars(args))

    TaskRunner(driver=driver).run(
        task_func=secondary_comment.run_flow,
    )
