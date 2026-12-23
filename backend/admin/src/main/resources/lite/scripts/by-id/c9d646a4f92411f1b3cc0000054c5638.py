# -*- coding: utf-8 -*-
"""Threads 作品搜索 - 按关键词或直达链接找到目标帖子并执行互动

流程与 ``tiktok/base/tiktok_article_search.py`` 保持一致：

    登录检查 → 关键词搜索 / 链接直达 → 浏览并按内容关键词筛选
    → 互动（停留 / 点赞 / 收藏 / 随机）→ 下一个关键词或链接

与 TikTok 版的差异只在定位与控件：Threads 的搜索结果列表用 ``post_text``
节点取正文，收藏入口藏在帖子右上角「更多」菜单里。
"""
import os
import random
import sys
import time
from dataclasses import dataclass, field

from appium.webdriver.common.appiumby import AppiumBy
from appium.webdriver.extensions.android.nativekey import AndroidKey

sys.path.append(os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))

from sma_autoui.engine import TaskRunner
from sma_autoui.driver import Driver, Device
from sma_autoui.common import logger, parse_multiline, register_task_name, raise_if_blocking
from sma_autoui.platform import Platform
from sma_autoui.config.script_args import BaseScriptArgs, add_dataclass_arguments, build_params
from sma_autoui.platform.threads import ThreadsLoginChecker


# 搜索入口：底部导航的 Search 标签
_SEARCH_ENTRY_LOCATORS = [
    (AppiumBy.XPATH, '//android.widget.Button[@resource-id="main_feed_search_button"]'),
    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Search"]'),
    (AppiumBy.XPATH, '//*[@content-desc="搜索"]'),
]

# 搜索输入框
_SEARCH_INPUT_LOCATORS = [
    (AppiumBy.CLASS_NAME, 'android.widget.EditText'),
    (AppiumBy.XPATH, '//android.widget.EditText'),
    (AppiumBy.XPATH, '//android.widget.AutoCompleteTextView'),
]

# 帖子正文节点：Threads 列表 / 详情页共用 resource-id=post_text
_POST_NODE_LOCATORS = [
    (AppiumBy.XPATH, '//android.view.View[@resource-id="post_text"]'),
    (AppiumBy.XPATH, '//*[@resource-id="post_text"]'),
    (AppiumBy.XPATH, '//*[contains(@resource-id,"post_text")]'),
]

# 兜底：版本差异导致 resource-id 缺失时，退化为可见文本节点再过滤
_FALLBACK_TEXT_LOCATORS = [
    (AppiumBy.XPATH, '//android.widget.TextView[@text!=""]'),
]

# 点赞按钮（详情页底部操作栏）
_LIKE_LOCATORS = [
    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="Like"]'),
    (AppiumBy.XPATH, '//android.widget.ImageView[@content-desc="Like"]'),
    (AppiumBy.XPATH, '//*[@content-desc="Unlike"]'),
    (AppiumBy.XPATH, '//*[@content-desc="赞"]'),
]

# 更多菜单：Threads 的收藏（Save）藏在右上角 ⋯ 里
_MORE_LOCATORS = [
    (AppiumBy.XPATH, '//android.widget.Button[@content-desc="More"]'),
    (AppiumBy.XPATH, '//*[@content-desc="More options"]'),
    (AppiumBy.XPATH, '//*[@content-desc="更多"]'),
]

# 菜单里的收藏项
_SAVE_LOCATORS = [
    (AppiumBy.XPATH, '//android.widget.Button[@text="Save"]'),
    (AppiumBy.XPATH, '//*[@text="Save"]'),
    (AppiumBy.XPATH, '//*[@text="收藏"]'),
    (AppiumBy.XPATH, '//*[@text="保存"]'),
]

# 界面控件文案，扫描时需要过滤掉（否则会被当成帖子正文）
_CHROME_TEXTS = {
    "Search", "Home", "Create", "Activity", "Profile", "Follow", "Following",
    "Like", "Unlike", "Comment", "Reply", "Share", "Repost", "Quote", "More",
    "Translate", "See more", "See translation", "For you", "Threads", "Send",
    "Post", "Cancel", "Done", "Back",
    "搜索", "首页", "创建", "动态", "个人主页", "关注", "已关注", "点赞",
    "评论", "回复", "分享", "转发", "更多", "翻译", "展开", "收起",
    "发送", "发布", "取消", "完成", "返回", "说点什么...",
}


def _format_locators(locators) -> str:
    """把选择器列表拼成可读字符串，用于失败时的中文报错。"""
    return "、".join("%s=%s" % (by, value) for by, value in locators)


@dataclass
class ThreadsArticleSearchParams(BaseScriptArgs):
    """Threads 作品搜索脚本业务参数"""
    search_keywords: str = field(default="", metadata={"help": "搜索关键词（换行分隔）", })
    content_match_keyword: str = field(default="", metadata={"help": "内容过滤关键词（换行分隔）", })
    target_url_list: str = field(default="", metadata={"help": "目标链接列表（换行分隔）", })
    action: int = field(default=1, metadata={
        "help": "操作类型",
        "choices": {0: "停留", 1: "点赞", 2: "收藏", 4: "随机"},
    })


class ThreadsArticleSearch:
    """Threads 作品搜索与互动业务类"""

    def __init__(self, driver: Driver, **kwargs):
        self.params = build_params(ThreadsArticleSearchParams, kwargs)
        self.driver = driver
        self.job_id = self.params.job_id  # 关联外部任务调度系统，用于日志追踪与数据上报
        self.account_id = self.params.account_id
        self.login_checker = ThreadsLoginChecker(driver, account_id=self.account_id)

        # 业务参数
        self.search_keywords_list = parse_multiline(self.params.search_keywords)
        self.content_match_keyword_list = parse_multiline(self.params.content_match_keyword)
        self.target_url_list = parse_multiline(self.params.target_url_list)
        self.action = self.params.action  # 0-stay, 1-like, 2-collect, 4-random

        # 状态变量（统一统计口径）
        self.view_count = 0

    # ================================================================
    #  打开目标
    # ================================================================
    def _open_link(self, url: str):
        """通过 ADB 直达打开帖子链接"""
        with self.driver.step(f"直达打开链接: {url[:50]}...", f"Open Link via ADB: {url[:50]}..."):
            self.driver.browser.open_url_in_app(
                url, Platform.THREADS.package, wait_seconds=12
            )
            self.driver.tap(self.driver.screen_width // 2, self.driver.screen_height // 2)
            self.driver.random_wait(8, 15)

    def _search_keyword(self, keyword: str):
        """按关键词搜索，并停在筛选出的目标帖子详情页"""
        with self.driver.step(f"搜索关键词: {keyword}", f"Search Keyword: {keyword}"):
            # 已在搜索结果页时可直接复用顶部搜索框续搜
            input_box = self.driver.find_element(
                locators=_SEARCH_INPUT_LOCATORS,
                timeout=3,
                intent=("搜索输入框", "search input box"),
            )
            if not input_box.found:
                entry = self.driver.find_element(
                    locators=_SEARCH_ENTRY_LOCATORS,
                    timeout=8,
                    intent=("搜索入口", "search entry"),
                )
                if entry.found:
                    entry.element.click()
                    logger.info("已点击搜索入口（元素定位）", "Search entry clicked (element)")
                else:
                    ocr = self.driver.find_ocr(
                        ["Search", "搜索"],
                        intent=("搜索入口", "search entry"),
                    )
                    if not ocr.found:
                        raise RuntimeError(
                            "未找到搜索入口，已尝试选择器：%s；OCR 文案：Search/搜索"
                            % _format_locators(_SEARCH_ENTRY_LOCATORS))
                    self.driver.tap_by_adb(*ocr.point)
                    logger.info("已点击搜索入口（OCR 兜底）", "Search entry clicked (OCR fallback)")

                self.driver.random_wait(3, 5, description=("等待搜索页加载", "Wait for search page"))
                input_box = self.driver.find_element(
                    locators=_SEARCH_INPUT_LOCATORS,
                    timeout=8,
                    intent=("搜索输入框", "search input box"),
                )
                if not input_box.found:
                    raise RuntimeError(
                        "未找到搜索输入框，已尝试选择器：%s"
                        % _format_locators(_SEARCH_INPUT_LOCATORS))

            editor = input_box.element
            editor.click()
            self.driver.random_wait(1, 2)
            # 点击后可能跳转到输入页，重新取一次输入框，避免元素失效
            refreshed = self.driver.find_element(
                locators=_SEARCH_INPUT_LOCATORS,
                timeout=5,
                intent=("清空并输入搜索词", "Clear and input keyword"),
            )
            if refreshed.found:
                editor = refreshed.element
            try:
                editor.clear()
            except Exception as exc:
                raise_if_blocking(exc)
                logger.warning("清空搜索框失败，直接覆盖输入: {}",
                               "Failed to clear search box, overwrite input: {}", exc)
            editor.send_keys(keyword)
            self.driver.random_wait(1, 2)
            self.driver.press_keycode(AndroidKey.ENTER)
            # 搜索结果首屏加载较慢，给足等待
            self.driver.random_wait(5, 8, description=("等待搜索结果加载", "Wait for search results"))
            logger.info("已搜索关键词: {}", "Searched keyword: {}", keyword)

            # 浏览并筛选内容
            self._browse_and_filter()

    # ================================================================
    #  浏览与筛选
    # ================================================================
    def _post_text(self, node) -> str:
        """读取帖子正文：text 优先，退化为 content-desc。"""
        try:
            text = (node.text or "").strip()
            if text:
                return text
            return (node.get_attribute("content-desc") or "").strip()
        except Exception as exc:
            raise_if_blocking(exc)
            return ""

    def _visible_posts(self):
        """取当前屏的帖子正文节点，resource-id 缺失时退化为文本节点。"""
        nodes = self.driver.find_element(
            find_all=True,
            locators=_POST_NODE_LOCATORS,
            timeout=5,
            intent=("查询文章描述", "search article description"),
        ).elements or []
        if not nodes:
            nodes = self.driver.find_element(
                find_all=True,
                locators=_FALLBACK_TEXT_LOCATORS,
                timeout=5,
                intent=("扫描可见文本节点", "scan visible text nodes"),
            ).elements or []
        return [node for node in nodes
                if len(self._post_text(node)) >= 2 and self._post_text(node) not in _CHROME_TEXTS]

    def _browse_and_filter(self):
        """浏览搜索结果并筛选内容，命中后进入帖子详情页"""
        with self.driver.step("浏览并筛选内容", "Browse and Filter Content"):
            max_swipes = 10
            swipe_count = 0

            while swipe_count < max_swipes:
                swipe_count += 1
                self.view_count += 1
                logger.info(f"浏览第{self.view_count}屏（第{swipe_count}次滑动）",
                            f"Browsing screen #{self.view_count} (swipe #{swipe_count})")

                posts = self._visible_posts()
                logger.info(f"当前屏找到{len(posts)}个帖子", f"Found {len(posts)} posts on current screen")

                found_target = False
                for post in posts:
                    try:
                        text = self._post_text(post)
                        logger.info(f"帖子正文: {text[:30]}...", f"Post content: {text[:30]}...")
                        # 未配置过滤词时直接取当前屏第一条，避免空过滤导致永不命中
                        if not self.content_match_keyword_list or any(
                                keyword.lower() in text.lower()
                                for keyword in self.content_match_keyword_list):
                            logger.info(f"找到匹配关键词的帖子: {text[:30]}...",
                                        f"Found matching post: {text[:30]}...")
                            post.click()
                            self.driver.random_wait(3)
                            found_target = True
                            break
                    except Exception as exc:
                        raise_if_blocking(exc)
                        continue

                if found_target:
                    logger.info("已定位到目标帖子", "Target post located")
                    return

                # Swipe up
                logger.info("未找到匹配内容，继续滑动...", "No matching content, swiping...")
                self.driver.smart_swipe(direction='UP', degree='MIDDLE', duration=800)
                self.driver.random_wait(2, 4)

            logger.warning("已达到最大滑动次数，未找到匹配内容",
                           "Max swipes reached, no matching content found")

    # ================================================================
    #  互动
    # ================================================================
    def _execute_action(self):
        """执行互动操作"""
        with self.driver.step("执行互动操作", "Execute Interaction"):
            logger.info(f"操作类型: {self.action}", f"Action type: {self.action}")

            if self.action == 0:
                # Stay only
                stay_time = random.uniform(300, 400)
                logger.info(f"停留{stay_time:.1f}秒", f"Staying for {stay_time:.1f}s")
                time.sleep(stay_time)

            elif self.action == 1:
                # Like
                self._like_post()

            elif self.action == 2:
                # Collect
                self._collect_post()

            elif self.action == 4:
                # Random
                actions = [self._like_post, self._collect_post]
                chosen = random.choice(actions)
                chosen()
                logger.info(f"随机选择: {chosen.__name__}", f"Random choice: {chosen.__name__}")

    def _like_post(self):
        """点赞帖子：优先点操作栏按钮，找不到就双击内容区（Threads 支持双击点赞）"""
        with self.driver.step("点赞帖子", "Like Post"):
            self.driver.random_wait(1, 3)
            like_btn = self.driver.find_element(
                locators=_LIKE_LOCATORS,
                timeout=5,
                intent=("点赞按钮", "like button"),
            )
            if like_btn.found:
                like_btn.element.click()
            else:
                logger.info("未找到点赞按钮，改用双击内容区", "Like button missing, double tap content")
                self.driver.tap(self.driver.screen_width // 2,
                                self.driver.screen_height // 2, n_clicks=2)
            self.driver.random_wait(1, 3)
            logger.info("点赞成功", "Liked successfully")

    def _collect_post(self):
        """收藏帖子：更多菜单 → 收藏"""
        with self.driver.step("收藏帖子", "Collect Post"):
            more_btn = self.driver.find_element(
                locators=_MORE_LOCATORS,
                timeout=5,
                intent=("更多菜单", "more menu"),
            )
            if not more_btn.found:
                logger.warning("未找到更多菜单，已尝试选择器：%s",
                               "More menu not found, tried: {}",
                               _format_locators(_MORE_LOCATORS))
                return
            more_btn.element.click()
            self.driver.random_wait(2, 3)

            save_btn = self.driver.find_element(
                locators=_SAVE_LOCATORS,
                timeout=5,
                intent=("收藏菜单项", "save menu item"),
            )
            if not save_btn.found:
                ocr = self.driver.find_ocr(["Save", "收藏", "保存"],
                                           intent=("收藏菜单项", "save menu item"))
                if not ocr.found:
                    logger.warning("未找到收藏菜单项，已尝试选择器：%s",
                                   "Save item not found, tried: {}",
                                   _format_locators(_SAVE_LOCATORS))
                    self.driver.press_keycode(AndroidKey.BACK)
                    return
                self.driver.tap_by_adb(*ocr.point)
            else:
                save_btn.element.click()

            self.driver.random_wait(3, 5)
            logger.info("收藏成功", "Collected successfully")

    # ================================================================
    #  主流程
    # ================================================================
    def run_flow(self):
        """搜索互动主流程"""
        # 检查登录状态并同步到数据库
        self.login_checker.ensure_logged_in()

        # Determine search mode
        if self.target_url_list:
            logger.info(f"使用URL模式，共{len(self.target_url_list)}个链接",
                        f"Using URL mode, {len(self.target_url_list)} links")
            search_list = self.target_url_list
        elif self.search_keywords_list:
            logger.info(f"使用关键词模式，共{len(self.search_keywords_list)}个关键词",
                        f"Using keyword mode, {len(self.search_keywords_list)} keywords")
            search_list = self.search_keywords_list
        else:
            logger.error("未提供搜索关键词或URL列表", "No search keywords or URLs provided")
            self.driver.record(("搜索作品", "searching posts"),
                               result=("未提供关键词或链接，任务结束",
                                       "No keywords or URLs, task ends"),
                               count=False)
            return

        # Process each item
        self.driver.record(("搜索作品", "searching posts"),
                           subject=(f"{len(search_list)} 个关键词/链接",
                                    f"{len(search_list)} keywords/links"),
                           result=("开始搜索并执行互动", "Started searching and interacting"))
        for i, search_value in enumerate(search_list, 1):
            with self.driver.step(f"处理第{i}/{len(search_list)}项",
                                  f"Processing item {i}/{len(search_list)}"):
                logger.info(f"处理: {search_value[:50]}...", f"Processing: {search_value[:50]}...")

                try:
                    if self.target_url_list:
                        # URL mode
                        self._open_link(search_value)
                    else:
                        # Keyword mode
                        self._search_keyword(search_value)

                    # Execute action
                    self._execute_action()
                    self.driver.record(("浏览作品", "browsing posts"), subject=search_value,
                                       result=("已完成本轮互动", "Interactions done for this round"))

                except Exception as exc:
                    raise_if_blocking(exc)
                    logger.error("处理失败: {}", "Failed: {}", str(exc))
                    self.driver.record(("浏览作品", "browsing posts"), subject=search_value,
                                       result=(f"处理失败已跳过：{str(exc)[:40]}",
                                               f"Failed and skipped: {str(exc)[:40]}"))
                    continue

        self.driver.record(("完成作品搜索", "finishing post search"),
                           result=(f"共处理 {len(search_list)} 项",
                                   f"Processed {len(search_list)} items in total"))

        logger.info("全部任务执行完毕", "All tasks completed")


# ==============================================================
# 程序入口
# ==============================================================
if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser()
    # 公共参数 + 业务参数由 DataClass 统一注册
    add_dataclass_arguments(parser, ThreadsArticleSearchParams)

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
        "noReset": True,  # 不重置 App 数据
        "fullReset": False,  # 完全重置（卸载重装）
        "forceAppLaunch": True,  # 重新启动，确保从指定 Activity 启动
        "systemPort": args.systemPort,
        "adbPort": args.adbPort,
        "newCommandTimeout": 2400,
        "skipDeviceInitialization": True,
        "skipUnlock": True,  # 跳过解锁，节省时间
        "autoGrantPermissions": True,  # 自动授权
        "disableWindowAnimation": True,  # 禁用动画，加速操作
        "uiautomator2ServerLaunchTimeout": 300000,  # 增加超时时间
    }

    driver = Driver(device=device, appium_url=args.appium_url, job_id=args.job_id,
                    desired_caps=desired_caps,
                    app_name=Platform.THREADS.app_name, app_version="1.0.0",
                    task_name=register_task_name("Threads 作品搜索", "Threads Article Search"))

    search = ThreadsArticleSearch(
        driver=driver,
        **vars(args)
    )

    TaskRunner(driver=driver).run(
        task_func=search.run_flow
    )
