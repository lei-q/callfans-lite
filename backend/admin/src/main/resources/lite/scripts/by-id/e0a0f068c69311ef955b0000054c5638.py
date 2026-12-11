# -*- coding: utf-8 -*-
# @Time      ： 2024-01-20 16:22:23
# @Author    ： author
# @File      :  main.py
import collections
import sys
import time
import base64
import random
import logging
import argparse
import datetime
import subprocess
import json
from io import BytesIO
from typing import Tuple

import cv2
import numpy as np
from abc import abstractmethod

from selenium.webdriver.common.actions.action_builder import ActionBuilder
from selenium.webdriver.common.actions.pointer_input import PointerInput
from selenium.webdriver.common.actions import interaction

from PIL import Image
from appium.webdriver.extensions.android.nativekey import AndroidKey
from selenium.webdriver import ActionChains
from selenium.common.exceptions import NoSuchElementException, WebDriverException, InvalidSessionIdException, \
    InvalidElementStateException, UnexpectedAlertPresentException, TimeoutException
from appium import webdriver
from appium.webdriver.common.appiumby import AppiumBy
from selenium.webdriver.support.ui import WebDriverWait
from selenium.webdriver.support import expected_conditions as EC

logging.basicConfig(level=logging.INFO,
                    format='%(asctime)s - %(filename)s[line:%(lineno)d] - %(levelname)s: %(message)s')
logger = logging

APP = "TIKTOK"

app_package_map = {
    "TWITTER": ("com.twitter.android", "com.twitter.app.main.MainActivity"),
    "TWITTER": ("com.twitter.android", ".StartActivity"),
    "FACEBOOK": ("com.facebook.katana", ".activity.FbMainTabActivity"),
    "FACEBOOK": ("com.facebook.katana", "com.facebook.katana.activity.FbMainTabActivity"),
    "YOUTUBE": ("com.google.android.youtube", "com.google.android.apps.youtube.app.WatchWhileActivity"),
    "TIKTOK": ("com.ss.android.ugc.trill", "com.ss.android.ugc.aweme.main.MainActivity",
               "com.ss.android.ugc.aweme.splash.SplashActivity"),
    "INS": ("com.instagram.android", "com.instagram.android.activity.MainTabActivity"),
    "CHROME": ("com.android.chrome", "org.chromium.chrome.browser.ChromeTabbedActivity")
}


class Aiautomator:

    def __init__(self, driver):
        self.driver = driver

    def take_screenshot(self) -> np.ndarray:
        """ADB截屏并转为OpenCV格式"""
        # 通过ADB截屏保存为临时文件
        subprocess.run("adb exec-out screencap -p > screen.png", shell=True)
        self.driver.save_screenshot('/tmp/screenshot.png')
        # 读取截图
        return cv2.imread("/tmp/screenshot.png")

    def find_template_pos(self, template_img: np.ndarray, threshold: float = 0.8) -> tuple:
        """模板匹配定位坐标"""
        screen_img = self.take_screenshot()
        # 灰度化处理提升性能
        screen_gray = cv2.cvtColor(screen_img, cv2.COLOR_BGR2GRAY)
        template_gray = cv2.cvtColor(template_img, cv2.COLOR_BGR2GRAY)

        # 使用TM_CCOEFF_NORMED算法
        res = cv2.matchTemplate(screen_gray, template_gray, cv2.TM_CCOEFF_NORMED)
        min_val, max_val, min_loc, max_loc = cv2.minMaxLoc(res)

        if max_val < threshold:
            raise ValueError("未找到匹配图片")

        # 计算中心点坐标（适配模板尺寸）
        h, w = template_gray.shape
        center_x = max_loc[0] + w // 2
        center_y = max_loc[1] + h // 2
        return center_x, center_y

    def base64_to_cvimage(self, base64_str: str) -> np.ndarray:
        # 清理和验证Base64
        if not base64_str:
            raise ValueError("输入字符串为空")

        # 去除数据URI前缀
        if base64_str.startswith("data:"):
            base64_str = base64_str.split(",", 1)[1]

        try:
            img_data = base64.b64decode(base64_str)
        except base64.binascii.Error:
            raise ValueError("Base64编码错误")

        # 验证图像完整性
        try:
            Image.open(BytesIO(img_data)).verify()
        except Exception as e:
            raise ValueError(f"图像数据损坏: {str(e)}")

        # 构造numpy数组
        nparr = np.frombuffer(img_data, dtype=np.uint8)

        # 多模式解码
        for flag in [cv2.IMREAD_COLOR, cv2.IMREAD_REDUCED_COLOR_2, cv2.IMREAD_UNCHANGED]:
            img = cv2.imdecode(nparr, flag)
            if img is not None:
                return img
        raise ValueError("OpenCV无法解码该图像数据")


class SwipeOrientation:
    UP = 'UP'
    DOWN = 'DOWN'
    LEFT = 'LEFT'
    RIGHT = 'RIGHT'


class SwipeDegree:
    Large = 'LARGE'
    Middle = 'MIDDLE'
    Small = 'SMALL'
    Smaller = 'SMALLER'


class AppiumOperate:

    def __init__(self, **kwargs):
        self.screen_width = None
        self.screen_height = None
        self.followProbability = kwargs.get("followProbability")
        self.likeProbability = kwargs.get("likeProbability")
        self.lookCommentProbability = kwargs.get("lookCommentProbability")
        self.sendCommentProbability = kwargs.get("sendCommentProbability")
        self.videoWatchDuration = kwargs.get("videoWatchDuration")
        self.app_package_info = app_package_map[APP]
        self.driver = None
        self.appium_url = kwargs.get("appium_url")
        self.deviceName = kwargs.get("deviceName")
        self.systemPort = kwargs.get("systemPort")
        self.adbPort = kwargs.get("adbPort")
        self.platformVersion = kwargs.get("platformVersion")
        # 养号时长
        self.seconds = kwargs.get("seconds")
        # 是否标签养号
        self.tag = kwargs.get("tag", False)
        # 点赞概率
        self.likeProbability = kwargs.get("likeProbability")
        #  收藏概率
        self.collectProbability = kwargs.get("collectProbability")
        self.app_package_info = app_package_map[APP]
        self.max_retries = 3
        self.failure_count = 0
        self.view_count = 0
        self.like_count = 0
        self.fav_count = 0
        self.follow_count = 0
        self.comment_count = 0
        self.look_comment_count = 0

    @abstractmethod
    def script(self):
        pass

    def run(self):
        """
        运行
        :return:
        """
        # quit previous driver
        while self.max_retries:
            try:
                if self.driver:
                    # 重试时先退出句柄
                    self.driver.quit()
                # self.adb_connect()
                self.connection()
                logger.info(f"appium 驱动初始化成功，已完成与设备「{self.deviceName}」的连接")
                time.sleep(5)

                logger.info(f'开始执行核心逻辑：「{datetime.datetime.now()}」')
                self.script()
                break
            except ProcessException as e:
                logger.error(f"养号逻辑异常: {e}")
                self.mislabeling()
                if e.interrupted:
                    self.normal_end()
                    sys.exit(1)
            except WebDriverException as e:
                logger.error(f"appium 服务启动异常: {e}")
                self.mislabeling()
            except ConnectionRefusedError as e:
                logger.error(f'http连接异常：{e}')
                self.mislabeling()
            except KeyboardInterrupt:
                logger.error("KeyboardInterrupt终止程序运行")
                self.mislabeling()
                self.normal_end()
                sys.exit(1)
            except Exception as e:
                logger.error(f"其他未知异常：{e}")
                self.mislabeling()
                self.normal_end()
                sys.exit(1)

        # retry
        if self.max_retries <= 0:
            raise ProcessException('重试次数已耗尽，仍然执行失败')
        else:
            self.normal_end()

    def mislabeling(self):
        """
        错误记录
        :return:
        """
        self.max_retries -= 1
        self.failure_count += 1
        logger.warning(f'失败「{self.failure_count}」次')

    def moments_conf(self):
        desired_caps = {
            "platformName": "Android",
            'platforVersion': self.platformVersion,
            "automationName": "UiAutomator2",
            "deviceName": self.deviceName,
            "udid": self.deviceName,
            "appPackage": self.app_package_info[0],
            "appActivity": self.app_package_info[1],
            "noReset": True,
            "fullReset": False,
            "systemPort": self.systemPort,
            "adbPort": self.adbPort,
            "appWaitForLaunch": True,
            "noSign": True,
            "autoLaunch": True,
            "newCommandTimeout": 180,
            "skipLogcatCapture": True,
            "disableWindowAnimation": True,
            "disableAndroidWatchers": True,
            "adbExecTimeout": 30000,
            "uiautomator2ServerInstallTimeout": 60000,
            "skipDeviceInitialization": True,
        }

        print(desired_caps)
        print(self.appium_url)
        return desired_caps

    def connection(self):
        """
        连接手机
        :return:
        """
        desired_caps = self.moments_conf()
        # 清理appium缓存
        logger.info("开始清理缓存")
        adb_command = f"adb -s {self.deviceName} -P {self.adbPort} shell pm clear io.appium.uiautomator2.server"
        subprocess.run(adb_command, shell=True, check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        logger.info("清理缓存完成")
        # self.driver = webdriver.Remote(self.appium_url, options=UiAutomator2Options().load_capabilities(desired_caps))
        self.driver = webdriver.Remote(self.appium_url, desired_caps)
        logger.info("Init success")
        self.screen_width, self.screen_height = self.get_window_size()
        # if self.screen_width != 1080 or self.screen_height != 1824:
        #     logger.warning(f'手机分辨率被修改，正在尝试重置分辨率')
        #     subprocess.run(f'adb -P {self.adbPort} -s {self.deviceName} shell wm size reset')
        #     time.sleep(2)
        #     self.screen_width, self.screen_height = self.get_window_size()

    def swipe(self, orientation=SwipeOrientation.UP, degree=SwipeDegree.Middle, duration=400, max_times=1,
              ignore_except=False, interval=(1, 3)):
        """
        滑动
        :param orientation: 滑动方向 :class:`SwipeOrientation`
        :param degree: 滑动范围 :class:`SwipeDegree`
        :param duration: 持续时长
        :param max_times: 最大滑动次数
        :param ignore_except: 是否忽略异常
        :param interval: 间隔时间
        :return:
        """

        for i in range(random.randint(1, max_times)):
            rnd = random.random()
            try:
                if orientation == SwipeOrientation.UP:

                    if degree == SwipeDegree.Small:
                        self.driver.swipe(self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.7 + 15 * rnd,
                                          self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.3 + 15 * rnd,
                                          duration)
                    elif degree == SwipeDegree.Smaller:
                        self.driver.swipe(
                            self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.7 + 15 * rnd,
                            self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.4 + 15 * rnd,
                            duration
                        )
                    elif degree == SwipeDegree.Middle:
                        self.driver.swipe(self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.8 + 15 * rnd,
                                          self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.1 + 15 * rnd,
                                          duration)
                    elif degree == SwipeDegree.Large:
                        self.driver.swipe(self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.9 + 15 * rnd,
                                          self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.1 + 15 * rnd,
                                          duration)

                elif orientation == SwipeOrientation.DOWN:
                    if degree == SwipeDegree.Small:
                        self.driver.swipe(self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.3 + 15 * rnd,
                                          self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.7 + 15 * rnd,
                                          duration)
                    elif degree == SwipeDegree.Middle:
                        self.driver.swipe(self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.1 + 15 * rnd,
                                          self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.8 + 15 * rnd,
                                          duration)
                    elif degree == SwipeDegree.Large:
                        self.driver.swipe(self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.1 + 15 * rnd,
                                          self.screen_width * 0.5 + 15 * rnd, self.screen_height * 0.9 + 15 * rnd,
                                          duration)
                elif orientation == SwipeOrientation.LEFT:
                    if degree == SwipeDegree.Small:
                        self.driver.swipe(self.screen_width * 0.7 + 15 * rnd, self.screen_height * 0.5 + 15 * rnd,
                                          self.screen_width * 0.3 + 15 * rnd, self.screen_height * 0.5 + 15 * rnd,
                                          duration)
                    elif degree == SwipeDegree.Large:
                        self.driver.swipe(self.screen_width * 0.9 + 15 * rnd, self.screen_height * 0.5 + 15 * rnd,
                                          self.screen_width * 0.1 + 15 * rnd, self.screen_height * 0.5 + 15 * rnd,
                                          duration)
                    elif degree == SwipeDegree.Middle:
                        self.driver.swipe(self.screen_width * 0.8 + 15 * rnd, self.screen_height * 0.5 + 15 * rnd,
                                          self.screen_width * 0.1 + 15 * rnd, self.screen_height * 0.5 + 15 * rnd,
                                          duration)
                elif orientation == SwipeOrientation.RIGHT:
                    if degree == SwipeDegree.Small:
                        self.driver.swipe(self.screen_width * 0.3 + 15 * rnd, self.screen_height * 0.5 + 15 * rnd,
                                          self.screen_width * 0.7 + 15 * rnd, self.screen_height * 0.5 + 15 * rnd,
                                          duration)
                    elif degree == SwipeDegree.Middle:
                        self.driver.swipe(self.screen_width * 0.1 + 15 * rnd, self.screen_height * 0.5 + 15 * rnd,
                                          self.screen_width * 0.8 + 15 * rnd, self.screen_height * 0.5 + 15 * rnd,
                                          duration)
                    elif degree == SwipeDegree.Large:
                        self.driver.swipe(self.screen_width * 0.1 + 15 * rnd, self.screen_height * 0.5 + 15 * rnd,
                                          self.screen_width * 0.9 + 15 * rnd, self.screen_height * 0.5 + 15 * rnd,
                                          duration)
            except InvalidElementStateException:
                logger.error(InvalidElementStateException, InvalidSessionIdException.args)
                if not ignore_except:
                    raise InvalidSessionIdException

            a, b = interval
            time.sleep(random.uniform(a, b))

    def get_window_size(self):
        size = self.driver.get_window_size()
        return size['width'], size['height']

    def tap(self, x, y, n_clicks=1):
        """
        点击
        :param x: 坐标 x 轴
        :param y: 坐标 y 轴
        :param resolution: 屏幕尺寸(宽，高) :class:`Tuple`
        :param n_clicks: 点击次数
        :return:
        """
        action = ActionChains(self.driver)
        # action.w3c_actions.pointer_action.move_to_location(x, y, self.screen_width, self.screen_height)
        action.w3c_actions.pointer_action.move_to_location(x, y)
        for i in range(n_clicks):
            action.w3c_actions.pointer_action.pointer_down()
            action.w3c_actions.pointer_action.pointer_up()
            action.w3c_actions.pointer_action.pause(duration=0.26)

        action.perform()

    def tap_template(self, template: collections.deque, n_clicks=1, except_msg=''):
        """
        点击图片
        :param template: 图片的 base64 码，是一个队列，可以放置多个，依次匹配直到找到为止
        :param n_clicks: 点击次数
        :param except_msg: 找不到时的报错信息
        :return:
        """
        ai = Aiautomator(self.driver)

        template_img = ai.base64_to_cvimage(template.popleft())
        try:
            x, y = ai.find_template_pos(template_img=template_img, threshold=0.9)
            self.tap(x, y, n_clicks)
        except Exception as e:
            logger.error(f'点击图片时无法从当前屏幕匹配到目标图像：{e}')
            if template.count() > 0:
                logger.warning(f'继续尝试匹配图像')
                self.tap_template(template, n_clicks, except_msg)
            else:
                raise ProcessException(except_msg)

    def normal_end(self):
        """
        正常结束
        :return:
        """
        time.sleep(random.randint(0, 5))
        logger.info("返回首页")
        self.driver.press_keycode(AndroidKey.HOME)
        logger.info("切换应用")
        self.driver.press_keycode(AndroidKey.APP_SWITCH)
        logger.info("清理后台任务")
        self.swipe(orientation=SwipeOrientation.UP, degree=SwipeDegree.Middle, max_times=1)

        if self.driver:
            self.driver.quit()
        logger.info("执行结束，正常退出")
        logger.info(f"执行失败的次数：{self.failure_count}")
        logger.info(f"共浏览{self.view_count}个作品, 点赞{self.like_count}个，评论{self.comment_count}个")

    def find_elements(self, by: AppiumBy,
                      value: str,
                      set_wait: Tuple[bool, int] = (False, 5),
                      no_such_element_except: Tuple[bool, str] = (False, "")):
        """
        查找元素，等待元素出现
        :param by: 元素查找方式
        :param value: 元素信息
        :param set_wait: 等待元素出现(是否开启，等待时长「秒」)
        :param no_such_element_except: 是否抛 no_such_element_except异常
        :return:
        """
        wait_visibility, wait_timeout = set_wait
        element = self.driver.find_elements(by, value)
        if not element and wait_visibility:
            wait = WebDriverWait(self.driver, wait_timeout)
            try:
                element = wait.until(EC.visibility_of_element_located((by, value)))
            except TimeoutException as e:
                logger.error(f'直到等待{wait_timeout}秒超时，也没有发现目标元素，by:{by}, value:{value}')
                logger.error(f'异常详情：{e}')

        if not element and no_such_element_except[0]:
            raise ProcessException(no_such_element_except[1])
        return element

    def find_elements_with_swipe_retry(self, by: AppiumBy, value: str, max_retries=3, set_wait=(False, 5)):
        """
        查找元素，支持上滑重试
        :param by: 元素查找方式
        :param value: 元素信息
        :param max_retries: 最大重试次数，默认 3 次
        :param set_wait: 等待元素出现(是否开启，等待时长「秒」)
        :return:
        """
        for attempt in range(max_retries):
            element = self.find_elements(by, value, set_wait)
            if element:
                return element
            self.swipe()

        raise NoSuchElementException(f'元素定位失败：{value} (重试{max_retries}次后)')


class Process(AppiumOperate):
    def script(self, start_time=None):
        try:
            if self.tag:
                # 主页按钮
                profile_btn = self.find_elements(by=AppiumBy.XPATH,
                                                 value='//android.widget.TextView[@text="Profile"]',
                                                 set_wait=(True, 5), no_such_element_except=(True, "无法进入 tk 主页"))
                profile_btn[0].click()
                time.sleep(2 * random.uniform(1, 1.5))

                # 点击更多按钮
                more_btn = self.find_elements(by=AppiumBy.XPATH,
                                              value='//android.widget.Button[@content-desc="Profile menu"]',
                                              set_wait=(True, 5), no_such_element_except=(True, "未找到更多按钮"))
                more_btn[0].click()
                time.sleep(3 * random.uniform(1, 1.5))

                # 点击tiktok studio按钮
                tiktok_studio_btn = self.find_elements(by=AppiumBy.XPATH,
                                                       value='//android.widget.TextView[@resource-id="com.ss.android.ugc.trill:id/qu" and @text="TikTok Studio"]',
                                                       set_wait=(True, 5),
                                                       no_such_element_except=(True, "未找到studio按钮"))
                tiktok_studio_btn[0].click()
                time.sleep(5 * random.uniform(1, 2))

                self.swipe(
                    orientation=SwipeOrientation.UP,
                    degree=SwipeDegree.Smaller,
                    duration=10,
                    max_times=1,
                    interval=(1, 3)
                )

                time.sleep(1 * random.uniform(1, 2))
                timeout = 120  # 设置最大等待时间：2分钟
                start_time = time.time()

                view_all = None
                while True:
                    view_all = self.find_elements(
                        by=AppiumBy.ANDROID_UIAUTOMATOR,
                        value='new UiSelector().text("View all")',
                        set_wait=(False, 0)  # 不使用内置等待，由外层控制
                    )

                    if view_all:
                        view_all[0].click()
                        logger.info("成功点击 View All 按钮")
                        break

                    # 判断是否超时
                    if time.time() - start_time > timeout:
                        raise ProcessException("等待 View All 按钮超时（2分钟）", interrupted=True)

                    logger.info("'View All' 按钮未找到，继续等待页面加载...")
                    time.sleep(5)  # 每隔 5 秒尝试一次
                time.sleep(3 * random.uniform(1, 2))

                timeout = 120  # 最大等待时间：2分钟
                start_time = time.time()

                video_btn = None
                while True:
                    video_btn = self.find_elements(
                        by=AppiumBy.ANDROID_UIAUTOMATOR,
                        value='new UiSelector().className("android.widget.FrameLayout").instance(9)',
                        set_wait=(False, 0)  # 不使用内置等待，由外层控制
                    )

                    if video_btn:
                        video_btn[0].click()
                        logger.info("点击第一个视频成功")
                        break

                    # 判断是否超时
                    if time.time() - start_time > timeout:
                        raise ProcessException("等待视频元素超时（2分钟）", interrupted=True)

                    logger.info("未找到视频元素，继续等待页面加载...")
                    time.sleep(5)  # 每隔5秒尝试一次

                time.sleep(2 * random.uniform(1, 2))
        except Exception as e:
            logger.error(e)
            raise

        try:
            if start_time is None:
                start_time = time.time()

            while True:
                elapsed_time = time.time() - start_time
                if elapsed_time >= self.seconds:
                    break

                time.sleep(random.uniform(10, 20))

                # 浏览作品数量+1
                self.view_count += 1

                # 点赞
                self.like_element(0.3, '//android.widget.ImageView[@content-desc="Like"]')
                # # 收藏
                self.fav_element(0.3,
                                 '//android.widget.ImageView[@resource-id="com.ss.android.ugc.trill:id/dvc"]')

                # 上划
                self.swipe(duration=200, interval=(10, 15))

                elapsed_time = time.time() - start_time
                logger.info(f"总执行时长: {elapsed_time}秒")
            # 打开腾讯管家清理内存
            time.sleep(3)
            self.open_tencent_manager()
        except Exception as e:
            logger.error(f"任务执行出错: {e}")
            raise

    def open_tencent_manager(self):
        """打开腾讯管家并清理内存"""
        tencent_manager_package = "com.tencent.qqpimsecure"
        tencent_manager_activity = "com.tencent.server.fore.QuickLoadActivity"

        try:
            logger.info("启动腾讯管家")
            self.driver.start_activity(tencent_manager_package, tencent_manager_activity)

            timeout = 120  # 最大等待时间：2分钟
            start_time = time.time()

            cleanup_button = None
            while True:
                cleanup_button = self.find_elements(
                    by=AppiumBy.ANDROID_UIAUTOMATOR,
                    value='new UiSelector().text("清理加速")',
                    set_wait=(False, 0)  # 不使用内置等待，由外层控制
                )

                if cleanup_button:
                    cleanup_button[0].click()
                    logger.info("成功点击 '清理加速' 按钮")
                    break

                # 判断是否超时
                if time.time() - start_time > timeout:
                    raise ProcessException("等待 '清理加速' 按钮超时（2分钟）", interrupted=True)

                logger.info("'清理加速' 按钮未找到，继续等待页面加载...")
                time.sleep(5)  # 每隔 5 秒尝试一次

            # 点击放心清理
            clean_button = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                              value='new UiSelector().resourceId("com.tencent.qqpimsecure.plugin.spacemanager:id/l1")',
                                              set_wait=(True, 3),
                                              no_such_element_except=(False, ''))
            if clean_button:
                clean_button[0].click()
            else:
                logger.info("无需清理")
            time.sleep(2 * random.randint(1, 2))
            # 返回主屏幕
            # self.driver.press_keycode(AndroidKey.HOME)
        except Exception as e:
            logger.error(f"启动腾讯管家时出错: {str(e)}")

    def like_element(self, *elements):
        # 点赞
        try:

            # 生成0-100的随机数
            random_num = random.randint(0, 100)

            # 如果随机数小于等于概率，则执行点赞
            if random_num <= self.likeProbability:
                like_buttons = None
                for ele in elements:
                    # '//android.widget.ImageView[@content-desc="Like"]'
                    like_buttons = self.find_elements(by=AppiumBy.XPATH,
                                                      value=ele,
                                                      set_wait=(True, 5),
                                                      no_such_element_except=(False, "未找到点赞按钮"))
                    if like_buttons:
                        break
                    else:
                        continue

                if like_buttons and isinstance(like_buttons, list) and len(like_buttons) > 0:
                    logger.info("点击点赞按钮")
                    like_buttons[0].click()
                    self.like_count += 1
                else:
                    logger.error("未找到点赞按钮")
            else:
                logger.info(f"随机数{random_num}大于点赞概率{self.likeProbability}，跳过点赞")
        except Exception as e:
            logger.error(f'此次点赞未生效：{e}')
            pass

    def fav_element(self, *elements):
        try:
            # 生成0-100的随机数
            random_num = random.randint(0, 100)

            # 如果随机数小于等于概率，则执行收藏
            if random_num <= self.collectProbability:
                fav_buttons = None
                for ele in elements:
                    fav_buttons = self.find_elements(by=AppiumBy.XPATH,
                                                     value=ele,
                                                     set_wait=(True, 5),
                                                     no_such_element_except=(False, "未找到收藏按钮"))
                    if fav_buttons:
                        break
                    else:
                        continue

                if isinstance(fav_buttons, list) and len(fav_buttons) > 0:
                    collect_button_attr = fav_buttons[0]
                    logger.info("点击收藏按钮")
                    try:
                        collect_button_attr.click()
                    except AttributeError:
                        # 收藏按钮总是报错，直接按坐标点击
                        actions = ActionChains(self.driver)
                        actions.w3c_actions = ActionBuilder(self.driver,
                                                            mouse=PointerInput(interaction.POINTER_TOUCH, "touch"))

                        actions.w3c_actions.pointer_action.move_to_location(1020, 1349)
                        actions.w3c_actions.pointer_action.pointer_down()
                        actions.w3c_actions.pointer_action.pointer_up()
                        actions.perform()
                    self.fav_count += 1
                else:
                    logger.error("未找到收藏按钮")
            else:
                logger.info(f"随机数{random_num}大于收藏概率{self.collectProbability}，跳过收藏")
        except Exception as e:
            logger.error(f'此次收藏未生效：{e}')


class ProcessException(Exception):
    """
    自定义进程异常类
    """

    def __init__(self, msg=None, interrupted=False, *args, **kwargs):  # real signature unknown
        """

        :param args:
        :param kwargs:
        :param interrupted 发生异常中断进程
        """
        # 异常信息
        self.msg = msg
        # 发生异常中断进程
        self.interrupted = interrupted


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument('-j', '--job_id', dest='job_id', type=str, default=None, required=True, help='target job_id')
    parser.add_argument('-u', '--appium_url', dest='appium_url', type=str, default=None, help='target appium_url')
    parser.add_argument('-d', '--deviceName', dest='deviceName', type=str, default=None, help='target deviceName')
    parser.add_argument('-s', '--systemPort', dest='systemPort', type=str, default=None, help='target systemPort')
    parser.add_argument('-a', '--adbPort', dest='adbPort', type=str, default=None, help='target adbPort')
    parser.add_argument('-p', '--platformName', dest='platformName', type=str, default=None, help='target platformName')
    parser.add_argument('-ver', '--platformVersion', dest='platformVersion', type=str, default=None,
                        help='target platformVersion')
    parser.add_argument('-v', '--variables', dest='variables', type=str, default='{}', help='target variables')
    parser.add_argument('-seconds', '--seconds', dest='seconds', type=int, default=300, help='seconds')
    parser.add_argument('-tag', '--tag', dest='tag', type=lambda x: (x.lower() in ['true', '1']), help='target tag')
    parser.add_argument('-likeProbability', '--likeProbability', dest='likeProbability', type=int, default=10,
                        help='likeProbability')
    parser.add_argument('-collectProbability', '--collectProbability', dest='collectProbability', type=int,
                        default=10, help='collectProbability')

    params = vars(parser.parse_args())
    Process(**params).run()
