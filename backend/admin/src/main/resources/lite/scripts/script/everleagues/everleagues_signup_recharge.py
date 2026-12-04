"""
Everleagues 注册充值脚本 - 用手机 Chrome 完成注册、邮箱验证码校验、绑卡与充值

Features:
    - 打开注册页，填写邮箱 / 名 / 姓
    - 用 F2e 码向解码平台轮询获取邮箱验证码并提交
    - 填写组织、银行卡与账单地址
    - 执行充值并截图留痕（无论是否捕获成功提示）

说明：
    - 全程在 Chrome 中进行，Appium 会话直接挂在 Chrome 上；
    - 页面是 Web 表单，输入框按页面出现顺序填写（卡片字段顺序见 EverleaguesSignupParams 字段声明）；
    - 解码平台接口按 ``{"f2e": <code>, "email": <email>}`` 提交，返回体里任意
      4-8 位数字字段都会被视为验证码；接口字段不同可改 ``_extract_code``。
"""
import sys
import os
import re
import time
import requests
from dataclasses import dataclass, field

from appium.webdriver.common.appiumby import AppiumBy

sys.path.append(os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))

from sma_autoui.engine import TaskRunner
from sma_autoui.driver import Driver, Device
from sma_autoui.common import logger, register_task_name
from sma_autoui.config.script_args import BaseScriptArgs, add_dataclass_arguments, build_params

CHROME_PACKAGE = "com.android.chrome"
CHROME_ACTIVITY = "com.google.android.apps.chrome.Main"


@dataclass
class EverleaguesSignupParams(BaseScriptArgs):
    """Everleagues 注册充值业务参数"""
    email: str = field(default="", metadata={"help": "注册邮箱", "required": True})
    first_name: str = field(default="", metadata={"help": "名（First Name）", "required": True})
    last_name: str = field(default="", metadata={"help": "姓（Last Name）", "required": True})
    signup_url: str = field(default="https://app.everleagues.com/sign-up",
                            metadata={"help": "注册页链接"})

    # 验证码
    f2e_code: str = field(default="", metadata={"help": "该邮箱对应的 F2e 码", "required": True})
    verify_api_url: str = field(default="", metadata={"help": "F2e 解码平台接口地址（返回验证码）"})
    code_timeout: int = field(default=120, metadata={"help": "轮询验证码的最长等待秒数"})
    code_interval: int = field(default=5, metadata={"help": "轮询验证码的间隔秒数"})

    # 组织 / 银行卡 / 账单地址
    org_name: str = field(default="", metadata={"help": "组织名称（页面要求时填写）"})
    card_holder: str = field(default="", metadata={"help": "持卡人姓名"})
    card_number: str = field(default="", metadata={"help": "卡号"})
    card_expiry: str = field(default="", metadata={"help": "有效期，格式 MM/YY"})
    card_cvc: str = field(default="", metadata={"help": "安全码 CVC"})
    billing_street: str = field(default="", metadata={"help": "账单地址街道"})
    billing_city: str = field(default="", metadata={"help": "城市"})
    billing_state: str = field(default="", metadata={"help": "州/省"})
    billing_zip: str = field(default="", metadata={"help": "邮编"})
    billing_country: str = field(default="United States", metadata={"help": "国家"})

    # 充值
    recharge_amount: str = field(default="", metadata={"help": "充值金额（留空则使用页面默认档位）"})
    success_timeout: int = field(default=90, metadata={"help": "等待充值成功提示的秒数"})


class EverleaguesSignupRecharge:
    """业务类：Everleagues 注册 + 验证 + 绑卡 + 充值"""

    def __init__(self, driver: Driver, **kwargs):
        self.params = build_params(EverleaguesSignupParams, kwargs)
        self.driver = driver
        self.job_id = self.params.job_id  # 关联外部任务调度系统，用于日志追踪与数据上报
        self.account_id = self.params.account_id

        self.email = self.params.email.strip()
        self.first_name = self.params.first_name.strip()
        self.last_name = self.params.last_name.strip()
        self.signup_url = self.params.signup_url.strip()
        self.f2e_code = self.params.f2e_code.strip()
        self.verify_api_url = self.params.verify_api_url.strip()
        self.code_timeout = self.params.code_timeout
        self.code_interval = max(1, self.params.code_interval)

        self.org_name = self.params.org_name.strip()
        self.billing_country = self.params.billing_country.strip()
        self.recharge_amount = self.params.recharge_amount.strip()

    # ================================================================
    #  通用页面操作
    # ================================================================
    def _edit_texts(self, timeout=10):
        """当前页面所有输入框（Chrome 里 Web 输入框会暴露成 EditText）"""
        result = self.driver.find_element(
            find_all=True,
            locators=[(AppiumBy.CLASS_NAME, "android.widget.EditText")],
            timeout=timeout,
            intent=("扫描输入框", "Scan input fields"),
        )
        return result.elements or []

    def _fill(self, element, value, label):
        """点击输入框并填入内容"""
        if not value:
            return
        try:
            element.click()
            self.driver.random_wait(0.5, 1)
            try:
                element.clear()
            except Exception:
                pass
            element.send_keys(value)
            logger.info("已填写 {}: {}", "Filled {}: {}", label,
                        "******" if "卡号" in label or "CVC" in label else value)
        except Exception as e:
            raise RuntimeError("%s 输入框填写失败 / failed to fill %s: %s" % (label, label, e)) from e

    def _fill_input_by_hint(self, hints, value, label):
        """按输入框自身的 text/content-desc 提示文字填写（如 Organization / Amount）"""
        for element in self._edit_texts(timeout=3):
            try:
                hint = ((element.get_attribute("text") or "")
                        + (element.get_attribute("content-desc") or ""))
            except Exception:
                continue
            if any(word in hint for word in hints):
                self._fill(element, value, label)
                return True
        return False

    def _click_text(self, candidates, timeout=5):
        """按文字点击（text / content-desc 都尝试），命中任意一个即返回"""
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
                result.element.click()
                self.driver.random_wait(1, 2)
                logger.info("已点击: {}", "Clicked: {}", text)
                return True
        return False

    def _wait_text(self, candidates, timeout):
        """等待页面出现任意一个文字，返回命中的文字"""
        deadline = time.time() + timeout
        while time.time() < deadline:
            for text in candidates:
                result = self.driver.find_element(
                    locators=[
                        (AppiumBy.XPATH, '//*[contains(@text, "%s")]' % text),
                        (AppiumBy.XPATH, '//*[contains(@content-desc, "%s")]' % text),
                    ],
                    timeout=2,
                    intent=("等待页面: %s" % text, "Wait for: %s" % text),
                )
                if result.found:
                    return text
            self.driver.random_wait(2, 3)
        return ""

    def _dismiss_browser_prompts(self):
        """关闭 Chrome 首次启动/同步/恢复标签等弹窗"""
        self._click_text([
            "Accept & continue", "No thanks", "Use without an account",
            "Got it", "Turn off", "Restore", "Not now",
        ], timeout=2)

    # ================================================================
    #  验证码：F2e 解码
    # ================================================================
    @classmethod
    def _extract_code(cls, payload):
        """从解码平台返回体里递归找 4-8 位验证码"""
        if isinstance(payload, dict):
            for key in ("code", "verify_code", "verification_code", "email_code", "value"):
                value = payload.get(key)
                if isinstance(value, (str, int)) and re.fullmatch(r"\d{4,8}", str(value).strip()):
                    return str(value).strip()
            for value in payload.values():
                found = cls._extract_code(value)
                if found:
                    return found
        elif isinstance(payload, (list, tuple)):
            for item in payload:
                found = cls._extract_code(item)
                if found:
                    return found
        else:
            match = re.search(r"\b(\d{4,8})\b", str(payload))
            if match:
                return match.group(1)
        return ""

    def _request_code(self):
        """请求一次解码平台，返回验证码（没有则空串）"""
        params = {"f2e": self.f2e_code, "email": self.email}
        try:
            resp = requests.post(self.verify_api_url, json=params, timeout=15)
            if resp.ok:
                code = self._extract_code(resp.json())
                if code:
                    return code
        except Exception as e:
            logger.warning("解码平台 POST 失败，尝试 GET: {}", "Decode platform POST failed, try GET: {}", e)

        try:
            resp = requests.get(self.verify_api_url, params=params, timeout=15)
            if resp.ok:
                body = resp.text
                try:
                    return self._extract_code(resp.json())
                except ValueError:
                    return self._extract_code(body)
        except Exception as e:
            logger.warning("解码平台 GET 失败: {}", "Decode platform GET failed: {}", e)
        return ""

    def _fetch_verification_code(self):
        """按 F2e 码轮询验证码，直到拿到或超时"""
        if not self.verify_api_url:
            logger.error("未配置 verify_api_url，无法获取邮箱验证码",
                         "verify_api_url not configured, cannot fetch email code")
            return ""

        with self.driver.step("获取邮箱验证码", "Fetch email verification code"):
            deadline = time.time() + self.code_timeout
            attempt = 0
            while time.time() < deadline:
                attempt += 1
                code = self._request_code()
                if code:
                    logger.info("第 {} 次请求拿到验证码: {}", "Verification code got on attempt {}: {}",
                                attempt, code)
                    self.driver.record(("获取验证码", "fetch verification code"),
                                       subject=self.email,
                                       result=("第 %d 次请求成功" % attempt,
                                               "Succeeded on attempt %d" % attempt),
                                       count=False)
                    return code
                logger.info("第 {} 次请求暂无验证码，{} 秒后重试",
                            "No code on attempt {}, retry in {}s", attempt, self.code_interval)
                time.sleep(self.code_interval)
        return ""

    # ================================================================
    #  各页面步骤
    # ================================================================
    def _open_signup_page(self):
        with self.driver.step("打开注册页", "Open signup page"):
            self.driver.browser.open_url(self.signup_url)
            self.driver.random_wait(8, 12)
            self._dismiss_browser_prompts()
            self.driver.random_wait(2, 4)

    def _fill_signup_form(self):
        with self.driver.step("填写注册信息", "Fill signup form"):
            edits = self._edit_texts()
            if len(edits) < 3:
                raise RuntimeError("注册邮箱/姓名输入框未出现 / signup inputs not found")
            self._fill(edits[0], self.email, "邮箱")
            self._fill(edits[1], self.first_name, "名")
            self._fill(edits[2], self.last_name, "姓")

            if not self._click_text(["Create your account!", "Create your account", "Sign Up", "Sign up"]):
                raise RuntimeError("创建账号按钮未出现 / create account button not found")

            self.driver.record(("提交注册", "submit signup"), subject=self.email,
                               result=("已提交注册表单", "Signup form submitted"))

    def _submit_verification_code(self):
        with self.driver.step("校验邮箱验证码", "Verify email code"):
            code = self._fetch_verification_code()
            if not code:
                raise RuntimeError("未取到邮箱验证码 / email verification code not fetched")

            edits = self._edit_texts(timeout=15)
            if not edits:
                raise RuntimeError("验证码输入框未出现 / verification code input not found")
            self._fill(edits[0], code, "验证码")
            if not self._click_text(["Verify", "Next", "Confirm", "Submit", "Continue", "Sign up"]):
                raise RuntimeError("验证码提交按钮未出现 / verify button not found")

            matched = self._wait_text(
                ["Create your first organization", "Your account was created successfully",
                 "organization was created"], timeout=90)
            if not matched:
                logger.warning("未识别到注册成功提示，继续按要求填写",
                               "Signup success hint not found, continue anyway")
            self.driver.record(("邮箱验证通过", "email verified"), subject=self.email,
                               result=("已进入组织创建页", "Reached organization setup"))

    def _fill_organization_and_card(self):
        with self.driver.step("填写组织与银行卡", "Fill organization and card"):
            edits = self._edit_texts(timeout=15)
            if not edits:
                raise RuntimeError("银行卡表单未出现 / card form not found")

            card_values = [
                ("持卡人", self.params.card_holder.strip()),
                ("卡号", self.params.card_number.strip()),
                ("有效期", self.params.card_expiry.strip()),
                ("CVC", self.params.card_cvc.strip()),
                ("街道", self.params.billing_street.strip()),
                ("城市", self.params.billing_city.strip()),
                ("州/省", self.params.billing_state.strip()),
                ("邮编", self.params.billing_zip.strip()),
            ]
            values = [value for _, value in card_values]
            labels = [label for label, _ in card_values]

            # 组织名称：优先按输入框提示文字定位；提示不可读时按“多一个输入框”兜底
            if self.org_name:
                if self._fill_input_by_hint(["Organization", "organization"], self.org_name, "组织名称"):
                    edits = self._edit_texts(timeout=5)
                elif len(edits) >= 9:
                    self._fill(edits[0], self.org_name, "组织名称")
                    edits = edits[1:]

            if len(edits) < len(values):
                logger.warning("银行卡表单输入框只有 {} 个，少于预期 {} 个",
                               "Card form has {} inputs, fewer than expected {}",
                               len(edits), len(values))

            for index, (label, value) in enumerate(zip(labels, values)):
                if index >= len(edits):
                    break
                self._fill(edits[index], value, label)

            # 国家是下拉框，先展开再选
            if self.billing_country:
                self._click_text(["Select a country", "Country", self.billing_country], timeout=5)
                self._click_text([self.billing_country], timeout=5)

            if not self._click_text(["Next", "Continue", "Save", "Add"]):
                raise RuntimeError("银行卡下一步按钮未出现 / card next button not found")

            self.driver.record(("绑定银行卡", "bind card"),
                               subject="****" + self.params.card_number.strip()[-4:],
                               result=("已提交卡片与账单地址", "Card and billing submitted"))

    def _recharge(self):
        with self.driver.step("执行充值", "Recharge"):
            self.driver.random_wait(3, 5)

            # 有金额输入框就填金额：优先按提示文字定位，页面只有一个输入框时直接用它
            if self.recharge_amount:
                if not self._fill_input_by_hint(
                        ["amount", "Amount", "Top up", "Recharge"], self.recharge_amount, "充值金额"):
                    edits = self._edit_texts(timeout=3)
                    if len(edits) == 1:
                        self._fill(edits[0], self.recharge_amount, "充值金额")
                logger.info("充值金额: {}", "Recharge amount: {}", self.recharge_amount)

            clicked = self._click_text([
                "Top up", "Add funds", "Recharge", "Buy", "Pay", "Subscribe",
                "Place order", "Confirm", "Next",
            ], timeout=8)
            if not clicked:
                logger.warning("未找到充值/支付按钮，可能需要页面上手动确认",
                               "Recharge/pay button not found, manual confirm may be needed")

            matched = self._wait_text(
                ["success", "Success", "Thank you", "payment was successful",
                 "recharge was successful", "Payment successful"],
                timeout=self.params.success_timeout)

            screenshot = ""
            try:
                screenshot = self.driver.take_screenshot()
            except Exception as e:
                logger.warning("充值截图失败: {}", "Recharge screenshot failed: {}", e)

            result = ("充值成功", "Recharge succeeded") if matched else \
                     ("已提交充值，未捕获成功提示", "Recharge submitted, success hint not captured")
            evidence = (("充值结果截图", screenshot),) if screenshot else None
            self.driver.record(("充值完成", "recharge finished"),
                               subject=self.email,
                               result=result,
                               evidence=evidence)
            if matched:
                logger.info("充值成功: {}", "Recharge succeeded: {}", self.email)
            else:
                logger.warning("充值结果未识别为成功，请查看截图",
                               "Recharge result not recognized as success, check screenshot")

    # ================================================================
    #  主流程
    # ================================================================
    def run_flow(self):
        """组合业务流"""
        self.driver.record(("开始注册充值", "start signup recharge"),
                           subject=self.email,
                           result=("准备在浏览器中完成注册并充值",
                                   "Ready to sign up and recharge in browser"))

        self._open_signup_page()
        self._fill_signup_form()
        self._submit_verification_code()
        self._fill_organization_and_card()
        self._recharge()

        self.driver.record(("完成注册充值", "finish signup recharge"),
                           subject=self.email,
                           result=("流程结束", "Flow finished"))


# ==============================================================
# 程序入口：组装底层引擎，驱动业务类运行
# ==============================================================
if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser()
    # 公共参数 + 业务参数由 DataClass 统一注册
    add_dataclass_arguments(parser, EverleaguesSignupParams)

    args = parser.parse_args()

    device = Device(device_name=args.deviceName, adb_port=args.adbPort)

    driver = Driver(device=device, appium_url=args.appium_url, job_id=args.job_id,
                    desired_caps={
                        "platformName": "Android",
                        "platformVersion": args.platformVersion,
                        "deviceName": args.deviceName,
                        "udid": args.deviceName,
                        "automationName": "UiAutomator2",
                        "appPackage": CHROME_PACKAGE,
                        "appActivity": CHROME_ACTIVITY,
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
                    },
                    app_name="chrome", app_version="1.0.0",
                    task_name=register_task_name("Everleagues 注册充值", "Everleagues Signup Recharge"))

    TaskRunner(driver=driver).run(
        task_func=EverleaguesSignupRecharge(driver=driver, **vars(args)).run_flow
    )
