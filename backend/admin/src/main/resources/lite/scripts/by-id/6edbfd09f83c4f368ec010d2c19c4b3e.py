# -*- coding: utf-8 -*-
"""Threads 登录脚本 —— 账号密码登录 + 本地 TOTP 通过二次验证 + 保存登录信息

流程（对应「应用登录阶段」流程图）：
    检查登录状态 →（需要换号时）退出当前账号 → 输入账号密码 → 提交登录
    → 二次验证：Try another way → Authentication app → 本地生成 6 位码 → 提交
    → 「保存登录信息」点 Save → 校验登录成功
    → 识别失败分支（账号不存在 / 账号密码错误 / 账号受限 / 需要实名 /
      验证码错误换窗口重试）
    → 落证据与关键结果

定位依据（Appium Inspector 实测）：登录页是内嵌 WebView，输入框不是 EditText 而是
``android.webkit.View``，提示文案落在 ``content-desc`` 上（如
``Username, email or mobile number`` / ``Password`` / ``Log in``）；
失败提示是原生弹层，正文在 ``resource-id=dialog_message`` 的 TextView 上。

2FA 密钥以 base32 形式作为 ``two_fa_secret`` 参数传入，由
:mod:`sma_autoui.common.totp` 在本地计算 6 位码（不走 2fa.live 之类的外部站点，
密钥不出本机，结果可复现）。

一次任务只登录一个账号：失败即结束并回报原因，换号由调度侧另起任务。
"""
import os
import sys
import time
from dataclasses import dataclass, field
from typing import List

from appium.webdriver.common.appiumby import AppiumBy

sys.path.append(os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))

from sma_autoui.engine import TaskRunner
from sma_autoui.driver import Driver, Device
from sma_autoui.common import logger, register_task_name
from sma_autoui.common.exceptions import ScriptBlockingError
from sma_autoui.common.totp import remaining_seconds, totp_wait_fresh
from sma_autoui.platform import Platform
from sma_autoui.ai import ScreenStateAgent
from sma_autoui.config.script_args import BaseScriptArgs, add_dataclass_arguments, build_params
from sma_autoui.platform.threads import ThreadsLoginChecker

# 已登录判据：底部导航的 Profile Tab（与 ThreadsLoginChecker 保持一致）
_PROFILE_TAB_LOCATORS = [
    (AppiumBy.XPATH, '//*[contains(@content-desc,"Profile")]'),
    (AppiumBy.ACCESSIBILITY_ID, 'Profile'),
    (AppiumBy.XPATH, '//*[contains(@content-desc,"profile")]'),
]

# 登录入口
_LOGIN_ENTRY_TEXTS = ["Log in with Instagram", "Log in", "Log in with username", "Use different account", "登录"]

# 登录表单：Threads/Instagram 登录页是内嵌 WebView，输入框不是 EditText，
# 而是 android.webkit.View，提示文案直接落在 content-desc / text 上（Appium Inspector 实测）。
_USERNAME_LOCATORS = [
    (AppiumBy.XPATH, '//*[@content-desc="Username, email or mobile number"]'),
    (AppiumBy.XPATH, '//*[contains(@content-desc,"Username, email")]'),
    (AppiumBy.XPATH, '//*[contains(@text,"Phone number, username")]'),
]
_PASSWORD_LOCATORS = [
    (AppiumBy.XPATH, '//*[@content-desc="Password"]'),
    (AppiumBy.XPATH, '//*[@text="Password"]'),
    (AppiumBy.XPATH, '//*[contains(@content-desc,"Password")]'),
]
_LOGIN_BUTTON_LOCATORS = [
    (AppiumBy.XPATH, '//*[@content-desc="Log in"]'),
    (AppiumBy.XPATH, '//*[@text="Log in"]'),
    (AppiumBy.XPATH, '//*[contains(@content-desc,"Log in")]'),
]
# 二次验证码输入框：优先原生 EditText，其次 WebView 里带 code / digit 提示的可点节点
_CODE_INPUT_LOCATORS = [
    (AppiumBy.XPATH, '//android.widget.EditText'),
    (AppiumBy.XPATH, '//android.webkit.View[contains(@content-desc,"digit")]'),
    (AppiumBy.XPATH, '//android.webkit.View[contains(@content-desc,"code")]'),
    (AppiumBy.XPATH, '//android.webkit.View[contains(@content-desc,"Code")]'),
]

# 原生错误弹层：实测 resource-id=dialog / dialog_message，正文在 dialog_message 上
_DIALOG_MESSAGE_LOCATORS = [
    (AppiumBy.ID, "dialog_message"),
    (AppiumBy.XPATH, '//*[@resource-id="dialog_message"]'),
]
_DIALOG_OK_TEXTS = ["OK", "Ok", "确定", "好"]
_ACCOUNT_NOT_FOUND_TEXTS = ["Incorrect Username", "doesn't appear to belong to an account",
                            "does not appear to belong to an account",
                            "find an account", "账号不存在", "账号名错误"]

# 页面状态文案
_TWO_FA_TEXTS = ["authentication app", "6-digit code", "Check your notifications",
                 "two-factor", "Try another way", "验证码", "身份验证器"]
_TRY_ANOTHER_TEXTS = ["Try another way", "Need another way to log in", "Other options",
                      "试试其他方式", "其他方式"]
_AUTH_APP_TEXTS = ["Authentication app", "Use authentication app", "Authenticator app",
                   "身份验证应用", "验证器应用"]
_NEXT_TEXTS = ["Next", "Continue", "Confirm", "Submit", "Verify", "下一步", "继续", "提交", "验证"]
_SAVE_LOGIN_TEXTS = ["Save your login info", "Save login info", "保存登录信息", "保存您的登录信息"]
_NOT_NOW_TEXTS = ["Not now", "Not Now", "以后再说", "暂不"]
# 登录成功后的推荐关注引导页（此时已登录，只是还没进信息流）
_SUGGESTED_TEXTS = ["Suggested people to follow", "Follow all", "推荐关注", "关注推荐"]
_CLOSE_GUIDE_TEXTS = ["Cancel", "Close", "Skip", "关闭", "跳过"]

_PASSWORD_ERROR_TEXTS = ["password you entered is incorrect", "your password was incorrect",
                         "password is incorrect", "incorrect password", "密码错误", "密码不正确"]
_INVALID_CODE_TEXTS = ["code you entered is incorrect", "code is incorrect", "invalid code",
                       "incorrect code", "验证码错误", "验证码无效", "码无效"]
_IDENTITY_TEXTS = ["Confirm your identity", "Verify your identity", "confirm your age",
                   "Add your birthday", "We need to confirm your identity",
                   "身份验证", "实名", "年龄确认"]
_ACCOUNT_BLOCKED_TEXTS = ["We suspect automated behavior", "has been suspended",
                          "account has been disabled", "account is restricted",
                          "Try again later", "账号受限", "账号异常", "账号被禁用", "无法登录"]

# AI 判定用的状态表：键与 _wait_state 的返回值一致，值写给视觉模型的判定标准
LOGIN_STATES = {
    "ok": "已登录主界面：底部出现 Home / Search / Activity / Profile 等图标导航，看不到账号密码表单",
    "save": "登录成功后出现「Save your login info?」弹层，按钮为 Save / Not now",
    "suggested": "登录成功后出现「Suggested people to follow」推荐关注引导页：标题、Follow all 按钮与底部导航，看不到账号密码表单",
    "2fa": "二次验证页：要求输入 6 位验证码，或让选择 Authentication app / 短信等验证方式",
    "2fa_invalid": "验证码错误的提示（原生弹层或页面红字）",
    "password": "密码错误的提示，如 The password you entered is incorrect",
    "account": "账号不存在或填写有误的提示，如 Incorrect Username / find your account",
    "blocked": "账号受限、被停用或存在自动化行为拦截的提示",
    "identity": "要求身份验证 / 实名 / 确认年龄的页面",
    "login": "仍停留在账号密码登录表单页，尚未登录成功",
}
# 可以结束轮询的状态（login 表示还没登录成功，继续等）
_DONE_STATES = ("ok", "save", "suggested", "2fa", "2fa_invalid", "password", "account", "blocked", "identity")


def _hits(source: str, candidates) -> bool:
    """页面源码里是否命中任意一个文案（大小写不敏感）"""
    if not source:
        return False
    text = source.lower()
    return any(word.lower() in text for word in candidates)


@dataclass
class ThreadsLoginParams(BaseScriptArgs):
    """Threads 登录业务参数"""
    username: str = field(default="", metadata={
        "help": "Instagram 账号（用户名 / 手机号 / 邮箱）", "required": True})
    password: str = field(default="", metadata={
        "help": "账号密码", "required": True})
    two_fa_secret: str = field(default="", metadata={
        "help": "2FA 密钥（base32 串，即验证器/2fa.live 里那串，可带空格）", "required": True})

    relogin: int = field(default=0, metadata={
        "help": "已登录时是否先退出当前账号再登录新账号：1=先退出，0=已登录则跳过",
        "choices": [0, 1]})
    # save_login: int = field(default=1, metadata={
    #     "help": "弹出「保存登录信息」时：1=点 Save，0=点 Not now",
    #     "choices": [0, 1]})
    code_retry: int = field(default=2, metadata={
        "help": "2FA 码未通过时的重试次数（每次换下一个 30 秒窗口）"})
    fresh_seconds: int = field(default=10, metadata={
        "help": "提交前要求动态码剩余有效秒数，不足则等下一个窗口"})
    timeout: int = field(default=20, metadata={"help": "单个页面状态的等待上限秒数"})


class ThreadsLogin:
    """Threads 登录业务类"""

    KEY_RESULT_FIELDS = [
        {"key": "account", "label": "账号", "type": "text"},
        {"key": "status", "label": "登录结果", "type": "text"},
        {"key": "reason", "label": "失败原因", "type": "text"},
        {"key": "screenshot", "label": "登录截图", "type": "attachment"},
    ]

    def __init__(self, driver: Driver, **kwargs):
        self.params = build_params(ThreadsLoginParams, kwargs)
        self.driver = driver
        self.job_id = self.params.job_id
        self.account_id = self.params.account_id
        self.login_checker = ThreadsLoginChecker(driver, account_id=self.account_id)

        self.username = (self.params.username or "").strip()
        self.password = self.params.password or ""
        self.two_fa_secret = (self.params.two_fa_secret or "").strip()
        self.relogin = bool(int(self.params.relogin or 0))
        self.code_retry = max(0, int(self.params.code_retry or 0))
        self.fresh_seconds = max(0, int(self.params.fresh_seconds or 0))
        self.timeout = max(5, int(self.params.timeout or 20))

        self.used_2fa = False
        self.need_identity = False
        self._key_result_registered = False

        # 页面状态判定走视觉模型：截图 + 精简 XML + 状态表
        self._state_agent = ScreenStateAgent()

    # ================================================================
    #  通用页面操作
    # ================================================================
    def _page_text(self) -> str:
        """当前页面源码（用于文案判断，取不到时返回空串）"""
        try:
            return self.driver.get_pruned_page_source() or ""
        except Exception as exc:
            logger.debug("获取页面源码失败: {}", "Get page source failed: {}", exc)
            return ""

    def _hits_now(self, candidates) -> bool:
        return _hits(self._page_text(), candidates)

    def _edit_texts(self, timeout=8) -> List:
        """当前页面的原生输入框（WebView 里的输入框不是 EditText，仅作兜底）"""
        result = self.driver.find_element(
            find_all=True,
            locators=[(AppiumBy.CLASS_NAME, "android.widget.EditText")],
            timeout=timeout,
            intent=("扫描输入框", "Scan input fields"),
        )
        return result.elements or []

    def _first(self, locators, timeout=5, intent=("定位控件", "locate widget")):
        """按候选定位器返回第一个命中的元素（找不到返回 None，不抛异常）"""
        result = self.driver.find_element(
            locators=locators, timeout=timeout, intent=intent)
        return result.element if result.found else None

    def _read_dialog(self) -> str:
        """读取原生错误弹层正文（resource-id=dialog_message），无弹层返回空串"""
        element = self._first(_DIALOG_MESSAGE_LOCATORS, timeout=2,
                              intent=("读取弹层文案", "read dialog message"))
        if element is None:
            return ""
        try:
            return (element.get_attribute("text") or "").strip()
        except Exception:
            return ""

    def _dismiss_dialog(self):
        """点掉原生弹层的 OK，避免遮挡后续定位"""
        if self._click_text(_DIALOG_OK_TEXTS, timeout=2):
            self.driver.random_wait(1, 1)

    def _click_text(self, candidates, timeout=5) -> bool:
        """按文案点击（text / content-desc 都尝试），命中任意一个即返回 True"""
        for text in candidates:
            result = self.driver.find_element(
                locators=[
                    (AppiumBy.XPATH, '//*[@text="%s"]' % text),
                    (AppiumBy.XPATH, '//*[contains(@text, "%s")]' % text),
                    (AppiumBy.XPATH, '//*[contains(@content-desc, "%s")]' % text),
                ],
                timeout=timeout,
                intent=("点击: %s" % text, "Click: %s" % text),
            )
            if result.found:
                try:
                    result.element.click()
                except Exception as exc:
                    logger.warning("点击 {} 失败: {}", "Click {} failed: {}", text, exc)
                    continue
                self.driver.random_wait(1, 2)
                logger.info("已点击: {}", "Clicked: {}", text)
                return True
        return False

    def _fill(self, element, value, label):
        """点击输入框并填入内容（日志里不回显密码）

        WebView 输入框（android.webkit.View）对 send_keys 支持不稳定，
        失败时回退到拟真输入（剪贴板 + 逐字符粘贴）。
        """
        if not value:
            return
        try:
            element.click()
            self.driver.random_wait(1, 1)
            try:
                element.clear()
            except Exception:
                pass
            element.send_keys(value)
        except Exception as exc:
            logger.warning("{} 常规输入失败，改用拟真输入: {}",
                           "{} send_keys failed, fallback to human typing: {}", label, exc)
            try:
                self.driver.type_text(element, value)
            except Exception as exc2:
                raise RuntimeError("%s 输入失败 / failed to fill %s: %s" % (label, label, exc2)) from exc2
        logger.info("已填写 {}: {}", "Filled {}: {}", label,
                    "******" if label in ("密码", "二次验证码") else value)

    def _profile_tab_present(self, timeout=1) -> bool:
        """底部是否已有 Profile Tab（= 已进入登录后的主界面）"""
        result = self.driver.find_element(
            locators=_PROFILE_TAB_LOCATORS,
            timeout=timeout,
            intent=("检查登录状态", "Check login status"),
        )
        return bool(result.found)

    # ================================================================
    #  页面状态判定
    # ================================================================
    def _judge_state(self, hint: str = "") -> str:
        """视觉模型判定当前页面状态；模型不可用、截图失败或判不出时返回空串。"""
        if not self._state_agent.available:
            return ""
        shot = self.driver.take_screenshot(
            purpose=("判定登录页面状态", "judge login page state"))
        if not shot:
            return ""
        out = self._state_agent.judge(
            shot, LOGIN_STATES, hint=hint, semantic_xml=self._page_text())
        if out is None:
            return ""
        logger.info("AI 判定页面状态: {}（置信度 {:.2f}）| {}",
                    "AI page state: {} (confidence {:.2f}) | {}",
                    out.state, out.confidence, (out.reason or "")[:80])
        return "" if out.state == "unknown" else out.state

    def _wait_state(self, timeout=None, hint="") -> str:
        """轮询页面状态：优先视觉模型判定，模型不可用时回退元素 / 文案判定。

        Returns:
            ok / save / suggested / 2fa / 2fa_invalid / password / account / blocked / identity，
            超时未识别时返回空串
        """
        deadline = time.time() + (timeout or self.timeout)
        while time.time() < deadline:
            if self._state_agent.available:
                state = self._judge_state(hint)
                if state in _DONE_STATES:
                    return state
                time.sleep(2)
                continue
            state = self._fallback_state()
            if state:
                return state
            time.sleep(1)
        logger.warning("页面状态判定超时（{} 秒）", "Page state detection timed out ({}s)",
                       timeout or self.timeout)
        return ""

    def _fallback_state(self) -> str:
        """视觉模型不可用时的兜底判定：Profile Tab + 原生弹层 + 页面文案。"""
        if self._profile_tab_present(timeout=1):
            return "ok"
        # 原生错误弹层优先：登录页是 WebView，失败原因通常在这个弹层里
        dialog = self._read_dialog()
        if dialog:
            lowered = dialog.lower()
            if any(word.lower() in lowered for word in _ACCOUNT_NOT_FOUND_TEXTS):
                return "account"
            if any(word.lower() in lowered for word in _PASSWORD_ERROR_TEXTS):
                return "password"
            if any(word.lower() in lowered for word in _INVALID_CODE_TEXTS):
                return "2fa_invalid"
            if any(word.lower() in lowered for word in _ACCOUNT_BLOCKED_TEXTS):
                return "blocked"
            if any(word.lower() in lowered for word in _IDENTITY_TEXTS):
                return "identity"
        source = self._page_text()
        if _hits(source, _ACCOUNT_NOT_FOUND_TEXTS):
            return "account"
        if _hits(source, _PASSWORD_ERROR_TEXTS):
            return "password"
        if _hits(source, _INVALID_CODE_TEXTS):
            return "2fa_invalid"
        if _hits(source, _IDENTITY_TEXTS):
            return "identity"
        if _hits(source, _ACCOUNT_BLOCKED_TEXTS):
            return "blocked"
        if _hits(source, _SUGGESTED_TEXTS):
            return "suggested"
        if _hits(source, _SAVE_LOGIN_TEXTS):
            return "save"
        if _hits(source, _TWO_FA_TEXTS):
            return "2fa"
        return ""

    # ================================================================
    #  登录步骤
    # ================================================================
    def _open_login_entry(self):
        """从 Threads 首屏进入登录页（未登录时首屏是 Log in with Instagram）"""
        if self._hits_now(_LOGIN_ENTRY_TEXTS):
            self._click_text(_LOGIN_ENTRY_TEXTS, timeout=5)
        # 部分版本首屏直接就是账号输入页，无需再点入口
        if self._first(_USERNAME_LOCATORS, timeout=3,
                       intent=("账号输入框", "username field")) is not None:
            return
        # 兜底再点一次（首屏文案可能延迟渲染）
        if not self._click_text(_LOGIN_ENTRY_TEXTS, timeout=5):
            raise ScriptBlockingError("未找到登录入口（Log in with Instagram）")

    # def _logout_current_account(self):
    #     """退出当前已登录账号（relogin=True 时使用）"""
    #     self.driver.find_element(
    #         locators=_PROFILE_TAB_LOCATORS, timeout=8,
    #         intent=("打开我的页面", "Open profile tab"), critical=True,
    #     ).element.click()
    #     self.driver.random_wait(2, 3)
    #
    #     if not self._click_text(["Settings and privacy", "Settings", "设置与隐私", "设置"], timeout=6):
    #         raise ScriptBlockingError("未能打开 Threads 设置页，无法退出当前账号")
    #     if not self._click_text(["Log out", "Log Out", "退出登录", "退出账号"], timeout=8):
    #         raise ScriptBlockingError("设置页未找到「Log out」")
    #     # 二次确认弹层
    #     self._click_text(["Log out", "Log Out", "退出登录", "退出账号"], timeout=5)
    #     self.driver.random_wait(2, 3)
    #     logger.info("已退出当前账号", "Logged out current account")

    def _fill_credentials(self):
        """填写账号与密码。

        登录页是内嵌 WebView：输入框是 android.webkit.View，提示文案在 content-desc 上，
        因此优先按实测文案精确定位；个别版本暴露成原生 EditText 时按顺序兜底。
        """
        username_box = self._first([(
            AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().className("android.widget.EditText").instance(0)',
        )], timeout=10,
            intent=("账号输入框", "username field"))
        password_box = self._first([(
            AppiumBy.ANDROID_UIAUTOMATOR, 'new UiSelector().className("android.widget.EditText").instance(1)',
        )], timeout=10,
            intent=("密码输入框", "password field"))

        if username_box is None or password_box is None:
            boxes = self._edit_texts(timeout=5)
            if len(boxes) >= 2:
                username_box = username_box or boxes[0]
                password_box = password_box or boxes[1]

        if username_box is None or password_box is None:
            raise ScriptBlockingError("登录页未找到账号 / 密码输入框（content-desc 未命中，且无两个 EditText）")

        self._fill(username_box, self.username, "账号")
        self._fill(password_box, self.password, "密码")
        self.driver.hide_keyboard()

    def _submit_login(self) -> str:
        """提交账号密码，返回提交后的页面状态"""
        button = self._first(_LOGIN_BUTTON_LOCATORS, timeout=8,
                             intent=("登录按钮", "login button"))
        if button is not None:
            button.click()
        elif not self._click_text(["Log in", "Log In", "Next", "Continue", "登录", "下一步"], timeout=4):
            raise ScriptBlockingError("登录页未找到提交按钮（Log in）")
        self.driver.random_wait(3, 4)
        state = self._wait_state(hint="刚提交账号密码，判断提交后的页面结果")
        logger.info("提交账号密码后页面状态: {}", "State after submitting credentials: {}", state)
        return state

    def _open_auth_app_way(self) -> bool:
        """把二次验证方式切到 Authentication app（部分账号需先点 Try another way）"""
        if self._click_text(_AUTH_APP_TEXTS, timeout=2):
            return True
        for _ in range(2):
            if not self._click_text(_TRY_ANOTHER_TEXTS, timeout=4):
                break
            if self._click_text(_AUTH_APP_TEXTS, timeout=5):
                return True
        return False

    def _fill_2fa_code(self, code: str):
        """把 6 位动态码填进验证码输入框并提交"""
        box = self._first(_CODE_INPUT_LOCATORS, timeout=10,
                          intent=("验证码输入框", "code input"))
        if box is None:
            raise ScriptBlockingError("二次验证页未找到验证码输入框")
        self._fill(box, code, "二次验证码")
        self.driver.hide_keyboard()
        # 多数版本输满 6 位会自动提交，没有自动提交时补点一次确认按钮
        self._click_text(_NEXT_TEXTS, timeout=3)

    def _next_window_code(self) -> str:
        """取下一个时间窗口的动态码（避免重复提交同一个已判错的码）"""
        time.sleep(remaining_seconds() + 0.5)
        return totp_wait_fresh(self.two_fa_secret, min_remaining=self.fresh_seconds)

    def _handle_2fa(self, state: str) -> str:
        """完成二次验证，返回验证后的页面状态"""
        self.used_2fa = True
        if state != "2fa":
            # 提交密码后没立刻识别到 2FA 页，再给一次渲染机会
            state = self._wait_state(timeout=8, hint="判断是否出现二次验证页")
        if self._open_auth_app_way():
            self._click_text(_NEXT_TEXTS, timeout=2)
        else:
            logger.warning("未点到 Authentication app，按验证码输入页直接尝试",
                           "Authentication app entry not clicked, try code input directly")

        if self._first(_CODE_INPUT_LOCATORS, timeout=8,
                       intent=("验证码输入框", "code input")) is None:
            raise ScriptBlockingError("二次验证页未出现验证码输入框")

        for attempt in range(self.code_retry + 1):
            code = (totp_wait_fresh(self.two_fa_secret, min_remaining=self.fresh_seconds)
                    if attempt == 0 else self._next_window_code())
            self.driver.record(
                ("提交动态码", "submit TOTP code"),
                subject=self.username,
                result=("第 %d 次提交（剩余有效期 %.0f 秒）" % (attempt + 1, remaining_seconds()),
                        "attempt %d (%.0fs left in window)" % (attempt + 1, remaining_seconds())),
            )
            with self.driver.step("填写并提交动态码", "Fill and submit TOTP code"):
                self._fill_2fa_code(code)
            state = self._wait_state(hint="刚提交 6 位动态验证码，判断验证结果")
            logger.info("动态码第 {} 次提交后状态: {}", "State after TOTP attempt {}: {}",
                        attempt + 1, state)
            if state != "2fa_invalid":
                return state
            # 验证码错误的提示是原生弹层，不点掉会挡住输入框
            self._dismiss_dialog()
            logger.warning("动态码被判定无效，等待下一个 30 秒窗口重试",
                           "TOTP rejected, retry in next 30s window")

        raise ScriptBlockingError("2FA 动态码连续 %d 次未通过（密钥是否正确？）" % (self.code_retry + 1))

    def _handle_save_login(self, force: bool = False):
        """处理「保存登录信息」弹层

        force=True 时跳过文案前置检查（AI 已判定当前有这个弹层，文案可能被截断）。
        """
        if not force and not self._hits_now(_SAVE_LOGIN_TEXTS):
            return False
        clicked = self._click_text(["Save", "Save info", "Save your login info", "保存"], timeout=5)
        if not clicked:
            # 没点到 Save 时兜底点 Not now，避免弹层遮挡后续登录状态判定
            self._click_text(_NOT_NOW_TEXTS, timeout=3)
        self.driver.random_wait(1, 2)

        return clicked

    def _dismiss_suggested_people(self) -> bool:
        """关闭登录后的「Suggested people to follow」推荐关注引导页

        优先点左上角 Close / Skip，其次点底部 Home 回到信息流；
        不点 Follow all，避免登录后批量关注推荐账号。
        """
        if self._click_text(_CLOSE_GUIDE_TEXTS, timeout=2):
            logger.info("已关闭推荐关注引导页", "Dismissed suggested-people guide")
            self.driver.random_wait(1, 2)
            return True

        home = self.driver.find_element(
            locators=[
                (AppiumBy.XPATH, '//*[contains(@content-desc,"Home")]'),
                (AppiumBy.ACCESSIBILITY_ID, 'Home'),
                (AppiumBy.XPATH, '//*[contains(@content-desc,"首页")]'),
            ],
            timeout=3,
            intent=("回到信息流", "back to feed"),
        )
        if home.found:
            home.element.click()
            logger.info("已通过底部 Home 退出推荐关注页", "Left suggested-people page via Home tab")
            self.driver.random_wait(1, 2)
            return True

        logger.warning("未能关闭推荐关注引导页", "Failed to dismiss suggested-people guide")
        return False

    def _sync_login_status(self):
        """把登录成功同步到账号表（失败只记日志，不影响登录结论）"""
        try:
            self.login_checker.sync_login_status()
        except Exception as exc:
            logger.warning("同步账号登录状态失败: {}", "Sync login status failed: {}", exc)

    def _verify_logged_in(self):
        """校验登录成功：优先 AI 判定，判不出时用底部 Profile Tab 兜底

        登录成功后可能停在两种过渡页：保存登录信息弹层（save）、
        推荐关注引导页（suggested），两者都算登录成功，处理后继续确认主界面。
        """
        for _ in range(4):
            state = self._judge_state(
                hint="账号密码与二次验证都已完成，确认是否已进入主界面") \
                if self._state_agent.available else ""

            if state == "ok":
                self._sync_login_status()
                return True
            if state == "save":
                # 保存登录信息弹层可能晚一点才出现，出现就顺手处理
                self._handle_save_login(force=True)
            elif state == "suggested":
                # 已登录成功，只是停在推荐关注引导页：关掉引导再确认
                self._dismiss_suggested_people()

            # 判定不出或误判成 save/suggested 时用 Profile Tab 兜底（登录表单页没有该 Tab）
            if state not in ("password", "account", "blocked", "identity") \
                    and self._profile_tab_present(timeout=2):
                self._sync_login_status()
                return True
            self.driver.random_wait(2, 3)
        return False

    # ================================================================
    #  结果落地
    # ================================================================
    def _register_key_result(self):
        if self._key_result_registered:
            return
        kr = self.driver.key_result
        kr.register_fields(self.KEY_RESULT_FIELDS)
        kr.configure(account_id=self.account_id)
        self._key_result_registered = True

    def _save_result(self, success: bool, reason: str = ""):
        """截关键节点截图，写过程报告与关键结果"""
        screenshot = ""
        try:
            screenshot = self.driver.take_screenshot()
        except Exception as exc:
            logger.warning("登录截图失败: {}", "Capture screenshot failed: {}", exc)

        staged = ""
        if screenshot:
            try:
                self._register_key_result()
                staged = self.driver.key_result.stage_image(screenshot, desc="登录结果")
            except Exception as exc:
                logger.warning("关键结果截图暂存失败: {}", "Stage screenshot failed: {}", exc)

        status_text = "登录成功" if success else "登录失败"
        self.driver.record(
            ("登录账号", "log in"),
            subject=self.username,
            result=(status_text + ("（" + reason + "）" if reason else ""),
                    ("success" if success else "failed") + ((" - " + reason) if reason else "")),
            evidence=[("登录页面", screenshot)] if screenshot else None,
            error=reason if not success else None,
        )
        try:
            self.driver.key_result.add(
                account=self.username,
                status=status_text,
                reason=reason,
                screenshot=staged,
            )
        except Exception as exc:
            logger.warning("写入关键结果失败: {}", "Failed to write key result: {}", exc)

    # ================================================================
    #  主流程
    # ================================================================
    def run_flow(self):
        """组合业务流：检查状态 → 登录 → 2FA → 保存登录信息 → 校验 → 落结果"""
        if not self.username or not self.password:
            raise ValueError("账号或密码为空：username / password 参数必填")
        if not self.two_fa_secret:
            raise ValueError("2FA 密钥为空：two_fa_secret 参数必填")

        self._register_key_result()
        self.driver.record(
            ("开始登录", "start login"),
            subject=self.username,
            result=("Threads 账号密码登录，relogin=%s" % (self.relogin),
                    "Threads credential login, relogin=%s"
                    % (self.relogin)),
        )

        # with self.driver.step("检查登录状态", "Check login status"):
        #     already = self._profile_tab_present(timeout=5)

        # if already and not self.relogin:
        #     logger.info("当前已是登录状态，跳过登录", "Already logged in, skip login")
        #     with self.driver.step("记录登录结果", "Save login result"):
        #         self._save_result(True, "当前已是登录状态，未重复登录")
        #     return
        #
        # if already and self.relogin:
        #     with self.driver.step("退出当前账号", "Log out current account"):
        #         self._logout_current_account()

        with self.driver.step("打开登录页", "Open login page"):
            self._open_login_entry()

        with self.driver.step("输入账号密码", "Fill credentials"):
            self._fill_credentials()

        with self.driver.step("提交登录", "Submit login"):
            state = self._submit_login()

        # 账号不存在 / 密码错误 / 受限 / 实名 都属于"这条账号没法继续"，直接终止
        _FAIL_STATES = ("account", "password", "blocked", "identity")

        if state in _FAIL_STATES:
            self._fail(state)

        if state in ("2fa", "2fa_invalid", ""):
            with self.driver.step("完成二次验证", "Complete two-factor"):
                state = self._handle_2fa(state)
            if state in _FAIL_STATES:
                self._fail(state)
            with self.driver.step("保存登录信息", "Save login info"):
                self._handle_save_login()
        if state == "save":
            with self.driver.step("保存登录信息", "Save login info"):
                self._handle_save_login()

        with self.driver.step("校验登录结果", "Verify login"):
            ok = self._verify_logged_in()

        if not ok:
            # 首页可能弹实名，先确认再报错，便于调度侧区分账号问题
            self.need_identity = self._hits_now(_IDENTITY_TEXTS)
            self._fail("identity" if self.need_identity else "")

        with self.driver.step("记录登录结果", "Save login result"):
            self._save_result(True, "已通过二次验证并保存登录信息" if self.used_2fa else "")

        logger.info("登录完成: {}", "Login finished: {}", self.username)

    def _fail(self, state: str):
        """按失败状态落结果并抛出阻断异常（不再重试）"""
        reasons = {
            "account": "账号不存在或填写有误（Incorrect Username）",
            "password": "账号密码错误",
            "blocked": "账号受限 / 存在安全拦截，需人工处理",
            "identity": "该账号要求实名或身份验证，无法直接登录",
            "": "登录结果校验失败：未进入主界面，且未识别到已知失败提示",
        }
        reason = reasons.get(state, reasons[""])
        logger.warning("登录失败: {}（{}）", "Login failed: {} ({})", self.username, reason)
        self._save_result(False, reason)
        raise ScriptBlockingError("Threads 登录失败：%s [account=%s]" % (reason, self.username))


# ==============================================================
# 程序入口
# ==============================================================
if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser()
    add_dataclass_arguments(parser, ThreadsLoginParams)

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

    driver = Driver(
        device=device,
        appium_url=args.appium_url,
        job_id=args.job_id,
        desired_caps=desired_caps,
        app_name=Platform.THREADS.app_name,
        app_version="1.0.0",
        task_name=register_task_name("Threads 登录", "Threads Login"),
    )

    TaskRunner(driver=driver).run(
        task_func=ThreadsLogin(driver=driver, **vars(args)).run_flow,
    )
