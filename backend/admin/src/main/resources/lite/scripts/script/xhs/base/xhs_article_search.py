"""
小红书 文章搜索脚本 - 通过链接或作者主页进入目标笔记，执行互动操作

Features:
    - 两种进入方式：URL 直接打开、作者主页按标题定位
    - 动作列表：0=停留、1=点赞、2=收藏、3=采集+舆情分析、4=评论
    - 采集模式会把标题/正文/截图/评论交给 ContentAgent 生成舆情分析，
      并把关键素材与结论写进「任务关键结果」文档
    - 支持用户自定义舆情分析要求（sentiment_requirement）
    - 文章数据按 project_id + 动作 + 账号 + 设备 IP 上报 Redis（附时间戳）
"""
import sys
import os
import re
from dataclasses import dataclass, field

from appium.webdriver.common.appiumby import AppiumBy
from appium.webdriver.extensions.android.nativekey import AndroidKey

from sma_autoui.platform.xhs import XHSLoginChecker

sys.path.append(os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))

from sma_autoui.engine import TaskRunner
from sma_autoui.driver import Driver, Device
from sma_autoui.common import logger, register_task_name, text_match_score
from sma_autoui.common.report import register_document, RedisReporter
from sma_autoui.ai import ContentAgent
from sma_autoui.models import parse_social_number
from sma_autoui.platform import extract_url, Platform
from sma_autoui.config.script_args import BaseScriptArgs, add_dataclass_arguments, build_params


@dataclass
class XHSArticleSearchParams(BaseScriptArgs):
    """小红书文章搜索脚本业务参数"""
    target_url: str = field(default="", metadata={"help": "目标文章链接（单个）", })
    action: int = field(default=0, metadata={
        "help": "操作类型（0=停留, 1=点赞, 2=收藏, 3=采集+舆情分析, 4=评论）"})
    # author_url: str = field(default="", metadata={"help": "主页进入模式：作者主页链接"})
    author_user_id: str = field(default="", metadata={"help": "主页进入模式：小红书号"})
    article_title: str = field(default="", metadata={"help": "主页进入模式：目标笔记标题"})
    title_match_threshold: int = field(default=30, metadata={"help": "标题相似度阈值（百分比，默认 30）"})
    project_id: str = field(default="", metadata={
        "help": "项目 ID：文章数据上报 Redis key 的命名空间；为空则只采集不上报", })
    # 自定义舆情分析要求：追加到 ContentAgent 的 prompt，如「重点关注负面口碑」
    sentiment_requirement: str = field(default="", metadata={
        "help": "自定义舆情分析要求（如：重点关注负面口碑/价格讨论），为空则用默认分析框架"})
    # 动作 4（评论）使用的单条评论内容
    comment: str = field(default="", metadata={"help": "评论内容（单条），动作 4 使用"})


class XHSArticleSearch:
    """业务类：小红书文章搜索与互动"""

    # 动作 → Redis key 里的英文动作段（key 统一用 ASCII，便于下游 ETL 解析）
    ACTION_KEYS = {0: "stay", 1: "like", 2: "collect", 3: "scrape", 4: "comment"}

    def __init__(self, driver: Driver, **kwargs):
        self.params = build_params(XHSArticleSearchParams, kwargs)
        self.driver = driver
        self.job_id = self.params.job_id  # 关联外部任务调度系统，用于日志追踪与数据上报
        self.account_id = self.params.account_id
        self.login_checker = XHSLoginChecker(driver, account_id=self.account_id)

        # 业务参数：目标文章链接（单个）
        self.target_url = extract_url(self.params.target_url, platform=Platform.XHS)
        # self.author_url = extract_url(self.params.author_url, platform=Platform.XHS)
        self.author_user_id = self.params.author_user_id.strip()
        self.article_title = self.params.article_title.strip()
        self.title_match_threshold = max(1, min(100, self.params.title_match_threshold)) / 100.0
        # 同项目所有文章的基础数据追加到同一个列表（见 _collect_metrics）
        self.project_id = (self.params.project_id or "").strip()
        # 自定义舆情分析要求
        self.sentiment_requirement = (self.params.sentiment_requirement or "").strip()

        # 文章数据上报：reporter 单例惰性共享
        self.reporter = RedisReporter()
        # 舆情分析 Agent（模型不可用时 available=False，分析自动跳过）
        self.content_agent = ContentAgent(requirement=self.sentiment_requirement)

        self.action = self.params.action
        # 单条评论内容（动作 4）
        self.comment = (self.params.comment or "").strip()
        # 本篇文章数据（标题/正文/截图/舆情分析），供关键结果使用
        self.current_url = ""
        self.current_article = {}
        # 关键结果业务列是否已注册（只注册一次）
        self._key_result_registered = False
        # 状态变量（统一统计口径）
        self.view_count = 0

    def _redis_key(self) -> str:
        """``dispatch:clue:convert:xhs_article:{project_id}``

        key 只按项目分组，保持与历史数据一致；动作 / 账号 / 设备 IP
        写在每行数据里（见 ``_collect_metrics`` 的 payload），下游按字段取值。
        """
        return "dispatch:clue:convert:xhs_article:%s" % self.project_id

    def _like(self):
        """点赞"""
        with self.driver.step("点赞", "Like"):
            try:
                screen_w = self.driver.screen_width
                screen_h = self.driver.screen_height
                self.driver.tap_by_adb(screen_w // 2, screen_h // 2, n_clicks=2)
                self.driver.random_wait(1, 3)
                logger.info("点赞成功", "Liked")
            except Exception as e:
                logger.warning("点赞失败: {}", "Like failed: {}", e)

    def _collect(self):
        """收藏"""
        with self.driver.step("收藏", "Collect"):
            try:
                collect_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.LinearLayout[contains(@content-desc, "收藏")]'),
                        (AppiumBy.XPATH, '//android.widget.Button[starts-with(@content-desc, "收藏")]'),
                    ],
                    timeout=5,
                    intent=("点击收藏", "Click collect"),
                ).element
                if collect_btn:
                    collect_btn.click()
                    self.driver.random_wait(1, 3)
                    logger.info("收藏成功", "Collected")
            except Exception as e:
                logger.warning("收藏失败: {}", "Collect failed: {}", e)

    def _scrape_content(self):
        """采集模式：收集标题/正文/截图/评论 → 舆情分析 → 写关键结果文档"""
        # 每篇笔记独立统计，避免多链接之间评论串在一起

        # 采集标题和内容
        is_video = self.driver.find_element(
            locators=[(AppiumBy.XPATH, '//android.view.ViewGroup[@content-desc="暂停"]')],
            timeout=5,
            intent=("检查是否是视频", "Check if it's a video"),
        ).element

        # 截图
        with self.driver.step("获取文章截图及正文", "get article screenshot and content"):
            tile_and_content = []
            note_picture_b64 = self.driver.take_screenshot()
            if is_video:
                video_note_content = self.driver.find_element(
                    locators=[(AppiumBy.XPATH,
                               '//android.widget.TextView[@resource-id="com.xingin.xhs:id/noteContentText"]')],
                    timeout=5,
                    intent=("检查是否是视频", "Check if it's a video"),
                ).element
                if video_note_content:
                    note_content_text = video_note_content.get_attribute("content-desc") or ""
                    if note_content_text.strip():
                        tile_and_content.append(note_content_text.strip())
            else:
                # 图文则直接截图吧
                self.driver.smart_swipe(direction='UP', degree='SMALL', duration=400)
                self.driver.random_wait(2, 4)

                text_views = self.driver.find_element(
                    find_all=True,
                    locators=[(AppiumBy.CLASS_NAME, "android.widget.TextView")],
                    timeout=5,
                    intent=("查找文本视图", "Find text views"),
                ).elements
                for tv in text_views:
                    text = tv.text
                    if text and text != "关注" and len(text.encode('utf-8')) > 18:
                        if text not in tile_and_content:
                            tile_and_content.append(text)
                        if len(tile_and_content) >= 2:
                            break

            # 滚动到评论区
        with self.driver.step("打开评论区域", "Open comment section"):
            self.open_comment_section(is_video)

            # 采集评论
        comments = []
        with self.driver.step("扫描一级评论、二级评论", "Collect comments and reply"):

            for scroll_count in range(10):
                try:
                    recycler = self.driver.find_element(
                        locators=[(AppiumBy.XPATH, '//androidx.recyclerview.widget.RecyclerView')],
                        timeout=5,
                        intent=("查找评论列表", "Find comment list"),
                    ).element
                    if not recycler:
                        logger.warning("评论列表未找到", "Comment list not found")
                        self.driver.record(action=("查看评论", "find comment list"), result=("未找到", "not found"))
                        break

                    with self.driver.step("扫描展开回复", "Scan and expand replies"):
                        # 尝试展开回复
                        for i in range(3):
                            expand_btn = self.driver.find_element(
                                locators=[
                                    (AppiumBy.XPATH, '//android.widget.TextView[starts-with(@text,"展开")]')
                                ],
                                timeout=2,
                                intent=("查找展开按钮", "Find expand button"),
                            ).element
                            if expand_btn:
                                expand_btn.click()
                                self.driver.random_wait(1, 2)
                            else:
                                break
                    with self.driver.step("扫描评论", "Scan comments"):
                        # items = recycler.find_elements(AppiumBy.XPATH, "./*")
                        text_views = recycler.find_elements(AppiumBy.XPATH,
                                                            "//androidx.recyclerview.widget.RecyclerView//android.widget.TextView")

                        # for item in items:
                        #     text_views = item.find_elements(AppiumBy.CLASS_NAME, "android.widget.TextView")
                        for tv in text_views:
                            try:
                                text = tv.text
                                x1, _, _, _ = self.driver.element_bounds(tv)
                                left = x1

                                if len(text.encode('utf-8')) > 12:
                                    entry = None
                                    if 200 > left > 150:
                                        entry = f"一级评论 : {text}"
                                    elif 200 < left < 300:
                                        entry = f"二级评论 : {text}"
                                    if entry and entry not in comments:
                                        comments.append(entry)
                            except Exception:
                                continue

                    self.driver.smart_swipe(direction='UP', degree='MIDDLE')
                    self.driver.random_wait(2, 4)

                    # 检查是否到底
                    if scroll_count > 3:
                        bottom = self.driver.find_element(
                            locators=[
                                (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().textContains("到底")'),
                                (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().textContains("被折叠的评论")'),
                            ],
                            timeout=2,
                            intent=("检查是否到底", "Check if reached bottom"),
                        ).element
                        if bottom:
                            logger.info("已到底", "Reached bottom")
                            break
                except Exception:
                    break

        # 采集完成后：交给内容 Agent 做舆情分析，并写入关键结果文档
        analysis = self._analyze_sentiment(tile_and_content, note_picture_b64, comments)
        self._write_key_result(tile_and_content, analysis, note_picture_b64, comments)

    # ----------------------------------------------------------------
    #  舆情分析 + 关键结果
    # ----------------------------------------------------------------
    def _analyze_sentiment(self, tile_and_content, note_picture_b64, comments):
        """把标题、正文、截图、评论交给 ContentAgent，返回分析文本（失败返回空串）。"""
        with self.driver.step("进行舆情倾向分析", "Analyze sentiment"):
            # 第一段当标题，其余当正文；图文模式下通常只采到正文，标题留空不影响分析
            title = (tile_and_content[0] if tile_and_content else "").strip()
            content = "\n".join(t for t in tile_and_content[1:] if t).strip()

            analysis = ""
            if self.content_agent.available:
                analysis = self.content_agent.content_analysis(
                    title=title,
                    content=content,
                    comments=comments,
                    image_b64=note_picture_b64,
                    requirement=self.sentiment_requirement,
                ) or ""
            else:
                logger.warning("内容模型不可用，跳过舆情分析",
                               "Content model unavailable, skip sentiment analysis")

            if analysis:
                self.driver.record(
                    ("舆情分析", "sentiment analysis"),
                    subject=title or "-",
                    result=(analysis[:60], analysis[:60]),
                )
            else:
                self.driver.record(
                    ("舆情分析", "sentiment analysis"),
                    subject=title or "-",
                    result=("未生成（模型不可用或调用失败）",
                            "Not generated (model unavailable or failed)"),
                    count=False,
                )
            return analysis

    # 本脚本产出的业务列：框架只管公共列，这些列在脚本里注册一次
    KEY_RESULT_FIELDS = [
        {"key": "action", "label": "动作", "type": "text"},
        {"key": "title", "label": "文章标题", "type": "text"},
        {"key": "source_url", "label": "文章链接", "type": "url"},
        {"key": "content", "label": "正文", "type": "text"},
        {"key": "comments_text", "label": "评论内容", "type": "text"},
        {"key": "comment_count_collected", "label": "采集评论数", "type": "number"},
        {"key": "analysis", "label": "舆情分析", "type": "text"},
        {"key": "screenshot", "label": "文章截图", "type": "attachment"},
    ]

    def _write_key_result(self, tile_and_content, analysis, note_picture_b64, comments):
        """把本篇的截图、标题、评论、舆情结论写成一条结构化关键结果。"""
        title = (tile_and_content[0] if tile_and_content else "").strip()
        content = "\n".join(t for t in tile_and_content[1:] if t).strip()
        try:
            kr = self.driver.key_result
            # 业务列只注册一次；公共列由框架自动补齐
            if not self._key_result_registered:
                kr.register_fields(self.KEY_RESULT_FIELDS)
                self._key_result_registered = True
            kr.configure(account_id=self.account_id,
                         action=self.ACTION_KEYS.get(self.action, "none"))
            kr.add(
                title=title,
                source_url=self.current_url,
                content=content,
                comments_text="\n".join(comments),
                comment_count_collected=len(comments),
                analysis=analysis,
                screenshot=kr.stage_image(note_picture_b64, desc="文章截图"),
            )
            logger.info("关键结果已登记: 标题={}，评论={} 条",
                        "Key result recorded: title={}, comments={}",
                        title[:30] or "-", len(comments))
        except Exception as e:
            logger.warning("写入关键结果失败: {}", "Failed to write key result: {}", e)

    # ----------------------------------------------------------------
    #  动作 4：发表评论（纯文本，不含点赞/收藏/图片评论）
    # ----------------------------------------------------------------
    def _interact_comment(self):
        """动作 4：在当前笔记上发送一条纯文本评论。"""
        with self.driver.step("发表评论", "Post comment"):
            text = self.comment
            if not text:
                logger.error("未配置评论内容", "No comment configured")
                self.driver.record(("发表评论", "post comment"),
                                   result=("跳过：未配置评论内容",
                                           "Skipped: no comment configured"),
                                   count=False)
                return
            try:
                self._leave_comment(text)
            except Exception as e:
                logger.warning("发表评论失败: {}", "Post comment failed: {}", e)
                self.driver.record(("发表评论", "post comment"),
                                   result=("失败：%s" % str(e)[:60], "Failed: %s" % str(e)[:60]),
                                   count=False)
                return
            self.driver.record(("发表评论", "post comment"),
                               subject=text,
                               result=("已发送评论", "Comment sent"))

    def _leave_comment(self, comment_text):
        """在当前页面发评论：自动判断视频/图文。"""
        with self.driver.step(f"发送评论: {comment_text}", f"Send comment: {comment_text}"):
            is_video = self.driver.find_element(
                locators=[(AppiumBy.XPATH, '//android.view.ViewGroup[@content-desc="暂停"]')],
                timeout=3,
                intent=("检测视频页面", "Detect video page"),
            ).element
            if is_video:
                self._leave_comment_video(comment_text)
            else:
                logger.info("可能是图文笔记，尝试图文评论", "May be article, trying article comment")
                self._leave_comment_article(comment_text)

    def _leave_comment_video(self, comment_text):
        """视频页发评论：点评论按钮 → 输入 → 发送。"""
        self.driver.random_wait(1, 3)

        comment_btn = self.driver.find_element(
            locators=[
                (AppiumBy.XPATH, '//android.widget.Button[starts-with(@content-desc, "评论")]'),
            ],
            timeout=5,
            intent=("点击评论按钮", "Click comment button"),
        ).element
        if comment_btn:
            comment_btn.click()
        self.driver.random_wait(3)

        input_elem = self.driver.find_element(
            locators=[(AppiumBy.CLASS_NAME, 'android.widget.EditText')],
            timeout=5,
            intent=("输入评论", "Type comment"),
            critical=True,
        ).element
        input_elem.click()
        self.driver.random_wait(2)
        input_elem = self.driver.find_element(
            locators=[(AppiumBy.CLASS_NAME, 'android.widget.EditText')],
            timeout=5,
            intent=("输入评论", "Type comment"),
            critical=True,
        ).element
        input_elem.send_keys(str(comment_text))
        self.driver.random_wait(2)

        send_btn = self.driver.find_element(
            locators=[(AppiumBy.XPATH, '//android.widget.TextView[@text="发送"]')],
            timeout=5,
            intent=("点击发送", "Click send"),
            critical=True,
        ).element
        send_btn.click()
        logger.info("视频评论成功: {}", "Video comment sent: {}", comment_text)

    def _leave_comment_article(self, comment_text):
        """图文笔记发评论：滚到评论区 → 点输入框 → 输入 → 发送。"""
        self.driver.random_wait(1, 3)
        self._scroll_to_comment_section()

        with self.driver.step("进行图文评论操作", "Perform article comment actions"):
            comment_input = self.driver.find_element(
                locators=[(AppiumBy.XPATH, '//android.widget.TextView[@content-desc="评论框"]')],
                timeout=5,
                intent=("点击评论输入框", "Click comment input"),
                critical=True,
            ).element
            comment_input.click()
            self.driver.random_wait(2, 3)

            input_box = self.driver.find_element(
                locators=[(AppiumBy.XPATH, '//android.widget.EditText')],
                timeout=5,
                intent=("输入评论", "Type comment"),
                critical=True,
            ).element
            input_box.send_keys(comment_text)
            self.driver.random_wait(1)

            send_btn = self.driver.find_element(
                locators=[(AppiumBy.XPATH, '//android.widget.TextView[@text="发送"]')],
                timeout=5,
                intent=("点击发送", "Click send"),
                critical=True,
            ).element
            send_btn.click()
        logger.info("图文评论成功: {}", "Article comment sent: {}", comment_text)

    def _scroll_to_comment_section(self):
        """向上滑动，直到出现评论输入区域。"""
        with self.driver.step("滚动到评论区域", "Scroll to comment section"):
            keywords = ["评论", "说出你的想法"]
            keyword_conditions = " or ".join([f"contains(@text, '{kw}')" for kw in keywords])

            for _ in range(10):
                elem = self.driver.find_element(
                    locators=[(AppiumBy.XPATH,
                               f'//android.widget.TextView[({keyword_conditions})]')],
                    timeout=3,
                    intent=("查找评论区域", "Find comment section"),
                ).element
                if elem:
                    self.driver.smart_swipe(direction='UP', degree='MIDDLE')
                    break
                self.driver.random_wait(2)
                self.driver.smart_swipe(direction='UP', degree='MIDDLE')

    def open_comment_section(self, is_video):
        """滚动到评论区域"""
        # 先检查是否是视频
        # if is_video:
        comment_btn = self.driver.find_element(
            locators=[(AppiumBy.XPATH, '//android.widget.Button[contains(@content-desc,"评论")]')],
            timeout=5,
            intent=("查找评论区域", "Find comment section"),
            critical=True
        ).element

        comment_btn.click()
        self.driver.random_wait(2, 4)

        # else:
        #     keywords = ["评论", "说出你的想法"]
        #     keyword_conditions = " or ".join([f"contains(@text, '{kw}')" for kw in keywords])
        #     for _ in range(10):
        #         elem = self.driver.find_element(
        #             locators=[(AppiumBy.XPATH,
        #                        f'//android.widget.TextView[({keyword_conditions})]')],
        #             timeout=3,
        #             intent=("查找评论区域", "Find comment section"),
        #         ).element
        #         if elem:
        #             self.driver.smart_swipe(direction='UP', degree='MIDDLE')
        #             return
        #         self.driver.smart_swipe(direction='UP', degree='MIDDLE')
        #     self.driver.random_wait(1)

    # def _save_data(self, tile_and_content, commit_list):
    #     """保存采集数据到 JSON"""
    #     summary = {
    #         "collection_time": now().isoformat(),
    #         "title_content_count": len(tile_and_content),
    #         "comments_count": len(commit_list),
    #         "title_content": tile_and_content,
    #         "comments": commit_list,
    #     }
    #
    #     # 直接写任务暂存目录，收尾上传的就是最新内容
    #     file_path = register_document(
    #         "文章采集数据.json", self.job_id, "文章采集数据")
    #     with open(file_path, 'w', encoding='utf-8') as f:
    #         json.dump(summary, f, ensure_ascii=False, indent=2)
    #
    #     logger.info("数据已保存至: {}", "Data saved to: {}", file_path)
    #     self.driver.record(("保存采集结果", "saving collection result"),
    #                        subject=os.path.basename(file_path),
    #                        result=("标题内容 %d 条，评论 %d 条"
    #                                % (len(tile_and_content), len(commit_list)),
    #                                "%d titles and %d comments"
    #                                % (len(tile_and_content), len(commit_list))))

    def _execute_action(self):
        """执行指定操作"""
        if not self.action:
            return
        action_map = {
            1: self._like,
            2: self._collect,
            3: self._scrape_content,
            4: self._interact_comment,
        }
        action_func = action_map.get(self.action)
        if action_func is None:
            logger.warning("未知动作类型: {}，跳过互动", "Unknown action: {}, skip", self.action)
            return
        action_func()
        self.driver.random_wait(5)
        self.driver.press_keycode(AndroidKey.BACK)

    # def _open_author_profile(self, author_url):
    #     """通过作者主页链接进入主页"""
    #     with self.driver.step("打开作者主页", "Open author profile"):
    #         self.driver.browser.open_url(author_url)
    #         self.driver.random_wait(12)

    #         open_btn = self.driver.find_element(
    #             locators=[
    #                 (AppiumBy.XPATH,
    #                  '//android.widget.Button[@resource-id="com.android.chrome:id/message_primary_button"]'),
    #             ],
    #             timeout=10,
    #             intent=("点击在小红书打开", "Click open in XHS"),
    #         ).element
    #         if open_btn:
    #             open_btn.click()
    #             self.driver.random_wait(3)
    #             logger.info("已点击在小红书打开", "Clicked open in XHS")
    #         else:
    #             go_to_app = self.driver.find_ocr(['去APP看更多', '内打开'],
    #                                              intent=("点击去APP看更多", "Click 'Go to App'"))
    #             if go_to_app.point:
    #                 x, y = go_to_app.point
    #                 self.driver.tap_by_adb(x, y)

    #         self.driver.random_wait(12)

    def _click_note_by_title(self, title):
        """扫描当前主页屏幕，按标题相似度点击最接近的笔记"""
        with self.driver.step(f"扫描笔记,匹配标题：{title}", f"Scan notes, match title: {title}"):
            best_el, best_text, best_score = None, "", 0.0
            candidates = self.driver.find_element(
                find_all=True,
                locators=[(AppiumBy.CLASS_NAME, "android.widget.FrameLayout")],
                timeout=5,
                intent=("查找所有文本", "Find note titles"),
            ).elements
            for el in candidates:
                try:
                    text = (el.get_attribute("content-desc") or "").strip()
                except Exception:
                    continue
                if len(text) < 4:
                    continue
                score = text_match_score(title, text)
                if score > best_score:
                    best_el, best_text, best_score = el, text, score

            if best_el is None or best_score < self.title_match_threshold:
                return False

            else:
                logger.info("标题相似度命中: 「{}」≈「{}」({:.0%})",
                            "Title matched: \"{}\" ≈ \"{}\" ({:.0%})",
                            title, best_text, best_score)
                best_el.click()
                return True

    def _search_user(self, user_id: str):
        """搜索用户"""
        with self.driver.step(f"搜索: {user_id}", f"Search: {user_id}"):
            # 点击搜索按钮
            search_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="搜索"]'),
                    (AppiumBy.XPATH, '//android.widget.ImageView[@content-desc="搜索"]'),
                    (AppiumBy.XPATH,
                     '(//android.view.ViewGroup[@resource-id="com.xingin.xhs:id/0_resource_name_obfuscated"])[2]/android.widget.TextView[@resource-id="com.xingin.xhs:id/0_resource_name_obfuscated"]'),
                ],
                timeout=5,
                intent=("点击搜索", "Click search"),
                # critical=True,
            ).element

            search_btn.click()
            self.driver.random_wait(2)

            # 输入搜索词
            search_edit = self.driver.find_element(
                locators=[
                    (AppiumBy.CLASS_NAME, 'android.widget.EditText'),
                ],
                timeout=5,
                intent=("输入搜索词", "Input search keyword"),
                critical=True,
            ).element
            if not search_edit:
                return

            search_edit.send_keys(user_id)
            self.driver.random_wait(2, 3)

            # 点击搜索确认
            confirm_btn = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().text("搜索")'),
                ],
                timeout=5,
                intent=("点击搜索确认", "Click search confirm"),
            ).element
            if confirm_btn:
                confirm_btn.click()
                self.driver.random_wait(3, 6)
                logger.info("完成搜索: {}", "Search completed: {}", user_id)
                self.driver.record(("搜索小红书号", "searching user id"),
                                   subject=user_id,
                                   result=("已提交", "Search submitted"))

            user_id_text = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, f'//android.widget.TextView[@text="小红书号：{user_id}"]'),
                ],
                timeout=5,
                intent=("定位用户 id 元素", "Locate user id element"),
            ).element

            if user_id_text:
                logger.info("用户 id 元素: {}", "User id element: {}", user_id_text.get_attribute("text"))
                self.driver.record(("搜索小红书号", "search user id"),
                                   subject=user_id_text.get_attribute("text"),
                                   result=("已搜索到当前小红书号", "User id found"))
                user_id_text.click()
                self.driver.random_wait(3, 5)
                return

            user_tab = self.driver.find_element(
                locators=[
                    (AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().text("用户")'),
                ],
                timeout=5,
                intent=("点击用户 tab", "Click user tab"),
            ).element
            if user_tab:
                # 倾向于看用户
                user_tab.click()
                self.driver.random_wait(3, 5)

            user_id_text = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, f'//android.widget.TextView[@text="小红书号：{user_id}"]'),
                ],
                timeout=5,
                intent=("定位用户 id 元素", "Locate user id element"),
                critical=True,
            ).element
            if user_id_text:
                logger.info("用户 id 元素: {}", "User id element: {}", user_id_text.get_attribute("text"))
                self.driver.record(("搜索小红书号", "search user id"),
                                   subject=user_id_text.get_attribute("text"),
                                   result=("已搜索到当前小红书号", "User id found"))
                user_id_text.click()
                self.driver.random_wait(3, 5)

            else:
                logger.error("未定位到用户 id 元素", "User id element not found")
                self.driver.record(("搜索小红书号", "search user id"),
                                   subject=user_id,
                                   result=("未搜索到当前小红书号", "User id not found"))

    def _read_stat(self, label, locators):
        """读取底部操作栏某个按钮上的计数（content-desc 形如「点赞 1657」）"""
        el = self.driver.find_element(
            locators=locators,
            timeout=2,
            intent=("获取%s数" % label, "Get %s count" % label),
        ).element
        if not el:
            return 0
        desc = el.get_attribute("content-desc") or ""
        return parse_social_number(desc.replace(label, "").strip())

    def _collect_metrics(self):
        """打开文章后采集点赞/收藏/评论数，按 project_id 上报 Redis。

        两种进入模式共用；report_list_with_timestamp 会自动附加毫秒时间戳。
        key 形如 ``dispatch:clue:convert:xhs_article:{project}:{action}:{account}:{ip}``，
        同项目 + 同动作 + 同账号 + 同设备的数据追加进同一个 list，下游按 timestamp 取序。
        返回本次采集的数据字典，便于调用方复用。
        """
        with self.driver.step("采集文章数据", "Collect article metrics"):
            self.driver.random_wait(2, 4)
            likes = self._read_stat("点赞", [
                (AppiumBy.XPATH, '//android.widget.Button[starts-with(@content-desc,"点赞")]'),
            ])
            collects = self._read_stat("收藏", [
                (AppiumBy.XPATH, '//android.widget.LinearLayout[contains(@content-desc, "收藏")]'),
                (AppiumBy.XPATH, '//android.widget.Button[starts-with(@content-desc,"收藏")]'),
            ])
            comments = self._read_stat("评论", [
                (AppiumBy.XPATH, '//android.widget.Button[starts-with(@content-desc,"评论")]'),
            ])

            data = {
                "account_id": self.account_id,
                "device_ip": self.driver.device_ip,
                "action": self.ACTION_KEYS.get(self.action, "none"),
                "like_count": likes,
                "collect_count": collects,
                "comment_count": comments,
            }
            logger.info("文章数据: 点赞={} 收藏={} 评论={}",
                        "Article metrics: likes={} collects={} comments={}",
                        likes, collects, comments)
            self.driver.record(("采集文章数据", "collect article metrics"),
                               result=("点赞 %d / 收藏 %d / 评论 %d" % (likes, collects, comments),
                                       "%d likes / %d collects / %d comments"
                                       % (likes, collects, comments)))

            if not self.project_id:
                logger.debug("未提供 project_id，跳过 Redis 上报",
                             "No project_id, skipping Redis report")
                return data
            # key 带上 动作 / 账号 / 设备 IP，多任务、多设备写入互不覆盖
            redis_key = self._redis_key()
            if self.reporter.report_list_with_timestamp(redis_key, data):
                logger.info("文章数据已上报 Redis: key={}",
                            "Article metrics reported to Redis: key={}", redis_key)
            return data

    def _process_url(self, url):
        """处理单个 URL"""
        with self.driver.step(f"处理链接: {url}", f"Process URL: {url}"):
            with self.driver.step("打开链接", "Open Link"):
                self.driver.browser.open_url(url)
                self.driver.random_wait(8, 12)

                open_btn = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//android.widget.TextView[contains(@text, "打开")]'),
                        (AppiumBy.XPATH,
                         '//android.widget.Button[@resource-id="com.android.chrome:id/message_primary_button"]'),
                    ],
                    timeout=10,
                    intent=("点击在小红书打开", "Click open in XHS"),
                ).element
                if open_btn:
                    open_btn.click()
                    self.driver.random_wait(3)
                    logger.info("已点击在小红书打开", "Clicked open in XHS")
                else:
                    go_to_app = self.driver.find_ocr(['去APP看更多', '内打开'],
                                                     intent=("点击去APP看更多", "Click 'Go to App'"))
                    if go_to_app.point:
                        x, y = go_to_app.point
                        self.driver.tap_by_adb(x, y)

                self.driver.random_wait(8, 12)

    def _find_note_by_title(self, title):
        for i in range(10):
            if self._click_note_by_title(self.article_title):
                self.driver.random_wait(3, 5)
                logger.info("已从主页打开目标笔记: {}", "Opened target note from profile: {}",
                            self.article_title)
                self.driver.record(("主页进入目标笔记", "open note from profile"),
                                   subject=self.article_title,
                                   result=("已进入笔记详情", "Note opened"))
                self._execute_action()
                # 仅点赞/收藏/评论需要「返回列表 → 重新打开 → 采集互动数据」；
                # 采集动作（3）本身已拿到正文/评论/舆情，不再来回刷新
                if self.action in (1, 2, 4):
                    self.driver.press_keycode(AndroidKey.BACK)
                    self.driver.random_wait(3, 5)
                    self._click_note_by_title(self.article_title)
                    self._collect_metrics()
                self.driver.record(("完成文章搜索", "finishing article search"),
                                   result=("任务结束", "Task finished"))
                logger.info("文章搜索任务完成", "Article search task completed")
                return

            logger.info("主页第 {} 屏未匹配到标题，继续下滑",
                        "Title not matched on profile screen {}, scrolling", i + 1)
            self.driver.smart_swipe(direction='UP', degree='MIDDLE')
            self.driver.random_wait(1, 3)

        self.driver.record(("下滑10次都未匹配到目标笔记", "scrolled 10 times but target note not found"),
                           result=("任务结束", "Task finished"))

    def run_flow(self):
        """主业务流"""

        # 检查登录状态
        self.login_checker.ensure_logged_in()

        self.driver.record(("开始文章搜索", "starting article search"),
                           result=("准备搜索作者或打开链接",
                                   "Ready to search keywords or open links"))

        # 确定进入方式：单个文章链接 或 作者主页 + 笔记标题
        if self.target_url:
            self.current_url = self.target_url  # 供关键结果记录来源链接
            max_retries = 2
            for attempt in range(max_retries + 1):
                try:
                    self._process_url(self.target_url)
                    # 文章打开后先采集基础数据，再执行互动，避免把本次点赞/收藏算进去
                    self._execute_action()
                    break
                except Exception as e:
                    if attempt < max_retries:
                        logger.warning("重试 {}/{}", "Retry {}/{}", attempt + 1, max_retries)
                        self.driver.random_wait(3)
                    else:
                        logger.error("处理链接最终失败: {}", "Final failure: {}", e)
        elif self.author_user_id and self.article_title:
            # 主页进入模式：打开作者主页链接 → 按标题相似度定位笔记
            with self.driver.step(f"主页进入: {self.author_user_id}", f"Open via profile: {self.author_user_id}"):
                # self._open_author_profile(author_url)
                # 这个主页的方式改为通过id进行搜索
                self._search_user(self.author_user_id)
            with self.driver.step(f"扫描笔记: {self.article_title}", f"Scan notes: {self.article_title}"):
                self._find_note_by_title(self.article_title)


# ==============================================================
# 程序入口：组装底层引擎，驱动业务类运行
# ==============================================================
if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser()
    # 公共参数 + 业务参数由 DataClass 统一注册
    add_dataclass_arguments(parser, XHSArticleSearchParams)

    args = parser.parse_args()

    package_info = (Platform.XHS.package, Platform.XHS.activity)

    # 1. 初始化环境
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
    driver = Driver(device=device, appium_url=args.appium_url, job_id=args.job_id, desired_caps=desired_caps,
                    app_name=Platform.XHS.app_name, app_version="1.0.0",
                    task_name=register_task_name("小红书文章搜索", "XHS Article Search"))

    # 2. 实例化业务类
    searcher = XHSArticleSearch(driver=driver, **vars(args))

    if args.action:
        keep_alive = False
    else:
        keep_alive = True
    # 3. 交给健壮的引擎运行
    TaskRunner(driver=driver, keep_alive=keep_alive).run(
        task_func=searcher.run_flow
    )
