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
import re
import json
import math
from io import BytesIO
from typing import Tuple

import cv2
import numpy as np
from abc import abstractmethod

from PIL import Image
from appium.webdriver.extensions.android.nativekey import AndroidKey
from selenium.webdriver import ActionChains
from selenium.common.exceptions import NoSuchElementException, WebDriverException, InvalidSessionIdException, \
    InvalidElementStateException, UnexpectedAlertPresentException, TimeoutException
from appium import webdriver
from appium.webdriver.common.appiumby import AppiumBy
from selenium.webdriver.support.ui import WebDriverWait
from selenium.webdriver.support import expected_conditions as EC
from selenium.webdriver.common.keys import Keys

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
    "Chrome": ("com.android.chrome", "org.chromium.chrome.browser.ChromeTabbedActivity")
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
        # 文件夹
        self.folder = kwargs.get("folder")
        # 文件
        self.file = self.parse_file(kwargs.get("file"))
        # 文本
        self.text = kwargs.get("text")
        # 音乐
        self.music = self.parse_music(kwargs.get("music"))
        # ai
        self.ai = self.parse_ai(kwargs.get("ai"))
        # 链接
        self.linkNumber = kwargs.get("linkNumber")
        # 音乐数量
        self.musicNumber = kwargs.get("musicNumber")
        # 商品名称
        self.productName = self.parse_ai(kwargs.get("productName"))
        self.app_package_info = app_package_map[APP]
        self.max_retries = 3
        self.failure_count = 0
        self.view_count = 0
        self.like_count = 0
        self.fav_count = 0
        self.follow_count = 0
        self.comment_count = 0
        self.look_comment_count = 0

    def parse_file(self, file_str):
        if not file_str:
            return ''

        try:
            # 尝试解析为 JSON 对象
            files = json.loads(file_str)
            if isinstance(files, list) and len(files) > 0:
                return files[0].get('url', '')
            elif isinstance(files, dict):
                return files.get('url', '')
            else:
                return ''
        except json.JSONDecodeError:
            # 处理非标准格式：形如 [{key=value,key=value}]
            try:
                result = []
                file_str = file_str.strip('[]')
                dict_strs = re.split(r'},?\s*', file_str)

                for dict_str in dict_strs:
                    if not dict_str.strip():
                        continue
                    current_dict = {}
                    items = re.findall(r'([^=,\s]+)\s*=\s*((?:[^,}]|\.)*)', dict_str.strip('{} '))
                    for key, value in items:
                        current_dict[key.strip()] = value.strip()
                    result.append(current_dict)
                return result[0].get('url', '') if result else ''
            except Exception as e:
                logger.error(f"解析 file 字符串时出错: {e}")
                return ''

    def parse_ai(self, ai_str):
        if isinstance(ai_str, str):
            if ai_str.lower() in ['true', '是', 'yes', 'on', '1']:
                return 1
            return 0
        elif isinstance(ai_str, (int, float)):
            return int(bool(ai_str))
        return 0

    def parse_music(self, music_str):
        if isinstance(music_str, str):
            if music_str.lower() in ['true', '是', 'yes', 'on', '1']:
                return 1
            return 0
        elif isinstance(music_str, (int, float)):
            return int(bool(music_str))
        return 0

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
                logger.error(f"发帖逻辑异常: {e}")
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
        # self.driver = webdriver.Remote(self.appium_url, options=UiAutomator2Options().load_capabilities(desired_caps))
        self.driver = webdriver.Remote(self.appium_url, desired_caps)
        logger.info("Init success")
        self.screen_width, self.screen_height = self.get_window_size()
        if self.screen_width != 1080 or self.screen_height != 1824:
            logger.warning(f'手机分辨率被修改，正在尝试重置分辨率')
            #subprocess.run(f'adb -P {self.adbPort} -s {self.deviceName} shell wm size reset')
            time.sleep(2)
            self.screen_width, self.screen_height = self.get_window_size()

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
            except InvalidElementStateException as e:
                logger.error(f"滑动失败：{e}", exc_info=True)
                if not ignore_except:
                    raise  # 抛出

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

    def find_elements(self, by: AppiumBy,
                      value: str,
                      set_wait: Tuple[bool, int] = (False, 5),
                      no_such_element_except: Tuple[bool, str] = (False, "")):
        wait_visibility, wait_timeout = set_wait
        elements = self.driver.find_elements(by, value)

        if not elements and wait_visibility:
            wait = WebDriverWait(self.driver, wait_timeout)
            try:
                element = wait.until(EC.visibility_of_element_located((by, value)))
                elements = [element]  # 确保始终是列表
            except TimeoutException as e:
                logger.error(f'直到等待{wait_timeout}秒超时，也没有发现目标元素，by:{by}, value:{value}')
                logger.error(f'异常详情：{e}')

        if not elements and no_such_element_except[0]:
            raise ProcessException(no_such_element_except[1])

        return elements  # 始终返回列表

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

    def get_url(self, url):
        logger.info('open url')
        print(url)
        self.driver.get(url)


class Process(AppiumOperate):
    def script(self):

        self.ready_post()

        self.select_file()

        self.publish_post()

    def ready_post(self):
        try:
            logger.info("tk 开始发帖")
            time.sleep(2 * random.randint(1, 3))

            creat_btn = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                           value='new UiSelector().resourceId("com.ss.android.ugc.trill:id/hig")',
                                           set_wait=(True, 5), no_such_element_except=(True, "无法点击创建按钮"))
            creat_btn[0].click()
            time.sleep(1 * random.randint(1, 3))

            upload_btn = self.find_elements(by=AppiumBy.XPATH,
                                            value='//android.widget.TextView[@text="Upload"]',
                                            set_wait=(True, 5), no_such_element_except=(True, "无法点击上传按钮"))
            upload_btn[0].click()
            time.sleep(1 * random.randint(1, 3))
        except Exception as e:
            logger.error(e)
            raise

    def select_file(self, ):
        logger.info('选择文件')
        try:

            select_all_btn = self.find_elements(by=AppiumBy.XPATH,
                                                value='(//android.widget.TextView[@text="All"])[1]',
                                                set_wait=(True, 5),
                                                no_such_element_except=(True, "无法选择all按钮"))
            select_all_btn[0].click()
            time.sleep(1 * random.randint(1, 3))

            minutes = 3 * 60
            logger.info("minutes: %s" % minutes)
            elapsed_time = 0
            start_time = time.time()
            # 点击文件夹按钮
            while True:
                elapsed_time = time.time() - start_time
                if elapsed_time >= minutes:
                    break
                select_folder_btn = self.find_elements(by=AppiumBy.XPATH,
                                                       value=f'//android.widget.TextView[@text="{self.folder}"]',
                                                       set_wait=(True, 5),
                                                       no_such_element_except=(False, "无法选择文件夹"))
                if select_folder_btn:
                    logger.info("找到文件夹,并点击成功")
                    select_folder_btn[0].click()
                    break
                else:
                    logger.info("未找到文件夹,继续查找")
                    self.swipe(
                        orientation=SwipeOrientation.UP,
                        degree=SwipeDegree.Small,
                        duration=80,
                        interval=(5, 10)
                    )
                    elapsed_time = time.time() - start_time
                    logger.info(f"已过去的时间:{elapsed_time}")

            time.sleep(1 * random.randint(1, 3))

            # 选择文件
            file_number = self.count_images_in_folder()
            for i in range(file_number):
                if file_number > 1:
                    logger.info(f"选择第{i}个文件")
                    file_btn = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                                  value=f'new UiSelector().resourceId("com.ss.android.ugc.trill:id/fhg").instance({i})',
                                                  set_wait=(True, 3),
                                                  no_such_element_except=(False, '无法定位文件')
                                                  )
                    file_btn[0].click()
                    logger.info("选择文件成功")
                    time.sleep(1 * random.randint(1, 3))
                else:
                    file_btn = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                                  value='new UiSelector().resourceId("com.ss.android.ugc.trill:id/fhg")',
                                                  set_wait=(True, 3),
                                                  no_such_element_except=(False, '无法定位文件')
                                                  )
                    file_btn[0].click()
                    logger.info("选择文件成功")
                    time.sleep(1 * random.randint(1, 3))

            time.sleep(2 * random.randint(1, 3))
            next_btn = self.find_elements(by=AppiumBy.XPATH,
                                          value=f'//android.widget.Button[@text="Next ({file_number})"]',
                                          set_wait=(True, 3),
                                          no_such_element_except=(False, ''))

            if not next_btn:
                next_btn = self.find_elements(by=AppiumBy.XPATH,
                                              value='//android.widget.Button[@resource-id="com.ss.android.ugc.trill:id/mos"]',
                                              set_wait=(True, 3),
                                              no_such_element_except=(True, '无法定位next按钮'))

            next_btn[0].click()
            time.sleep(5 * random.randint(1, 3))

            if self.music:
                self.select_music()

            next_btn = self.find_elements(by=AppiumBy.XPATH,
                                          value='//android.widget.TextView[@text="Next"]',
                                          set_wait=(True, 3),
                                          no_such_element_except=(True, '无法定位下一步按钮'))
            next_btn[0].click()
            time.sleep(1 * random.randint(1, 3))

        except Exception as e:
            logger.warning(f'此次选择文件无效：{e}')
            raise

    def select_music(self):
        try:
            if self.music == 1:
                add_music_btn = self.find_elements(by=AppiumBy.XPATH,
                                                   value='//android.widget.ImageView[@resource-id="com.ss.android.ugc.trill:id/bpc"]',
                                                   set_wait=(True, 3),
                                                   no_such_element_except=(True, '无法定位添加音乐按钮'))
                add_music_btn[0].click()
                time.sleep(2 * random.randint(1, 3))

                favorites_btn = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                                   value='new UiSelector().text("Favorites")',
                                                   set_wait=(True, 3),
                                                   no_such_element_except=(True, '无法定位收藏音乐按钮'))
                favorites_btn[0].click()
                time.sleep(2 * random.randint(1, 3))

                # 根据 musicNumber 除以 7 四舍五入，再随机取值去滑动屏幕次数，滑动完后根据随机数 7 内的值进行点击
                if self.musicNumber is None or self.musicNumber <= 0:
                    raise ProcessException("musicNumber 参数无效", interrupted=True)

                # 计算分组数（每组最多 7 首）
                group_count = math.ceil(self.musicNumber / 7)

                # 随机选择一个组（从 0 开始）
                selected_group = random.randint(0, group_count - 1)
                logger.info(f"随机选择第:{selected_group}组")

                # 滑动次数 = selected_group
                for i in range(selected_group):
                    self.swipe(orientation=SwipeOrientation.UP, degree=SwipeDegree.Smaller, duration=300)
                    logger.info(f"随机滑动第:{i}组")
                    time.sleep(1)  # 每次滑动后稍作等待，确保页面加载

                # 在该组内随机选择一首音乐（最多 7 首）
                selected_index = random.randint(0, 6)
                logger.info(f"选择第:{selected_index} 首音乐")

                fav_music = self.find_elements(
                    by=AppiumBy.ANDROID_UIAUTOMATOR,
                    value=f'new UiSelector().resourceId("com.ss.android.ugc.trill:id/fw5").instance({selected_index})',
                    set_wait=(True, 3),
                    no_such_element_except=(True, '无法定位音乐列表')
                )
                fav_music[0].click()
                time.sleep(2 * random.randint(1, 3))

                # 确定视频原生和音乐的音量
                volume_btn = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                                value='new UiSelector().text("Volume")',
                                                set_wait=(True, 3),
                                                no_such_element_except=(True, '无法定位音量按钮'))
                volume_btn[0].click()
                time.sleep(2 * random.randint(1, 3))

                # 滑动原声音量
                original_sound = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                                    value='new UiSelector().resourceId("com.ss.android.ugc.trill:id/l92")',
                                                    set_wait=(True, 3),
                                                    no_such_element_except=(True, '无法定位原声音量'))
                if original_sound and isinstance(original_sound, list) and len(original_sound) > 0:
                    actionChains = ActionChains(self.driver)
                    actionChains.click_and_hold(original_sound[0]) \
                        .move_by_offset(-80, 0) \
                        .pause(0.5) \
                        .release() \
                        .perform()

                music_sound = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                                 value='new UiSelector().resourceId("com.ss.android.ugc.trill:id/l93")',
                                                 set_wait=(True, 3),
                                                 no_such_element_except=(True, '无法定位音乐音量'))
                if music_sound and isinstance(music_sound, list) and len(music_sound) > 0:
                    actionChains = ActionChains(self.driver)
                    actionChains.click_and_hold(music_sound[0]) \
                        .move_by_offset(-230, 0) \
                        .pause(0.5) \
                        .release() \
                        .perform()

                time.sleep(2 * random.randint(1, 3))

                done_btn = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                              value='new UiSelector().resourceId("com.ss.android.ugc.trill:id/g2_")',
                                              set_wait=(True, 3),
                                              no_such_element_except=(True, '无法定位完成按钮'))
                done_btn[0].click()
                time.sleep(2 * random.randint(1, 3))

        except Exception as e:
            logger.warning(f'此次选择音乐无效：{e}')
            raise ProcessException("此次选择音乐无效", interrupted=True)

    def adb_connect(self):
        try:
            command = "adb connect " + self.deviceName
            logger.info("adb指令:" + command)
            subprocess.run(command, shell=True, check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        except subprocess.CalledProcessError as e:
            print(f"Error: {e.stderr.decode('utf-8')}")
            return None

    def count_images_in_folder(self):
        logger.info("连接手机后开始查找文件数量")
        self.adb_connect()
        try:
            command = f'adb -s {self.deviceName} shell find "/sdcard/Movies/{self.folder}" -type f -name "*.jpg" -o -name "*.jpeg" -o -name "*.png" -o -name "*.mp4" -o -name "*.mov" -o -name "*.avi"'
            logger.info(f"adb指令: {command}")
            result = subprocess.run(
                command,
                shell=True,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                text=True,
                errors='ignore'
            )
            if result.returncode != 0:
                logger.error(f"执行失败: {result.stderr}")
                return None
            file_list = result.stdout.splitlines()
            count = len(file_list)
            logger.info(f"找到 {count} 个文件")
            return count
        except Exception as e:
            logger.error(f"发生异常: {str(e)}")
            return None

    def publish_post(self):
        logger.info("准备发布")
        try:
            title_input = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                             value='new UiSelector().resourceId("com.ss.android.ugc.trill:id/de2")',
                                             set_wait=(True, 3),
                                             no_such_element_except=(True, '无法定位标题输入框'))
            time.sleep(3 * random.randint(1, 2))

            # 发送text
            title_input[0].send_keys(self.text)
            logger.info("发送标题成功")
            time.sleep(2 * random.randint(1, 2))

            if self.linkNumber is not None:
                logger.info("准备挂小黄车")
                add_link_btn = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                                  value='new UiSelector().text("Add link ")',
                                                  set_wait=(True, 3),
                                                  no_such_element_except=(True, '无法定位添加链接按钮'))
                add_link_btn[0].click()
                time.sleep(1 * random.randint(1, 2))

                product_btn = self.find_elements(by=AppiumBy.XPATH,
                                                 value='//android.widget.TextView[@resource-id="com.ss.android.ugc.trill:id/nyt" and @text="Product"]',
                                                 set_wait=(True, 3),
                                                 no_such_element_except=(True, '无法定位产品按钮'))
                product_btn[0].click()
                time.sleep(1 * random.randint(1, 2))

                # 查找并点击 Add 按钮（根据你的实际 UI 修改 XPath）
                add_btn = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                             value=f'new UiSelector().text(" Add").instance({self.linkNumber})',
                                             set_wait=(True, 3),
                                             no_such_element_except=(True, '无法定位添加商品按钮'))
                add_btn[0].click()
                time.sleep(2 * random.randint(1, 3))

                # 关闭键盘
                self.driver.hide_keyboard()
                logger.info("关闭键盘成功")

                # #  输入商品名称
                # if self.productName:
                #     product_name_text = self.find_elements(by=AppiumBy.XPATH,
                #                                            value='//com.bytedance.ies.xelement.input.LynxInputView',
                #                                            set_wait=(True, 3),
                #                                            no_such_element_except=(True, '无法定位商品名称输入框'))
                #     # 清理内容
                #     product_name_text[0].clear()
                #     time.sleep(1 * random.randint(1, 2))
                #     # 输出新名称
                #     product_name_text[0].send_keys(self.productName)
                #     time.sleep(1 * random.randint(1, 2))

                # 添加商品
                add_button = self.find_elements(by=AppiumBy.XPATH,
                                                value='//com.lynx.tasm.behavior.ui.LynxFlattenUI[@content-desc="Add"]',
                                                set_wait=(True, 3),
                                                no_such_element_except=(True, '无法定位add按钮'))
                add_button[0].click()
                time.sleep(1 * random.randint(1, 2))

            if self.ai == 1:
                more_btn = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                              value='new UiSelector().text("More options")',
                                              set_wait=(True, 3),
                                              no_such_element_except=(True, '无法定位更多按钮'))
                more_btn[0].click()
                time.sleep(1 * random.randint(1, 2))

                ai_btn = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                            value='new UiSelector().text("AI-generated content")',
                                            set_wait=(True, 3),
                                            no_such_element_except=(True, '无法定位AI按钮'))
                ai_btn[0].click()
                time.sleep(1 * random.randint(1, 2))

                turn_on_btn = self.find_elements(by=AppiumBy.XPATH,
                                                 value='//android.widget.Button[@text="Turn on"]',
                                                 set_wait=(True, 3),
                                                 no_such_element_except=(False, ''))
                if turn_on_btn:
                    turn_on_btn[0].click()
                    logger.info("出现Turn on按钮,点击")
                    time.sleep(1 * random.randint(1, 2))
                else:
                    logger.info("跳过Turn on按钮")

                time.sleep(2 * random.randint(1, 2))
                # 返回上一级
                self.driver.back()

            publish_btn = self.find_elements(by=AppiumBy.XPATH,
                                             value='//android.widget.Button[@content-desc="Post"]',
                                             set_wait=(True, 3),
                                             no_such_element_except=(True, '无法定位发布按钮'))
            publish_btn[0].click()
            time.sleep(30 * random.randint(1, 2))

        except Exception as e:
            logger.warning(f'此次发帖无效：{e}')
            raise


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
    parser.add_argument('-folder', '--folder', dest='folder', type=str, default='{}', help='folder')
    parser.add_argument('-file', '--file', dest='file', type=str, default='{}', help='file')
    parser.add_argument('-text', '--text', dest='text', type=str, default='{}', help='text')
    parser.add_argument('-music', '--music', dest='music', type=str, default=None, help='music')
    parser.add_argument('-ai', '--ai', dest='ai', type=str, default='{}', help='ai')
    parser.add_argument('-linkNumber', '--linkNumber', dest='linkNumber', type=int, default=None, help='linkNumber')
    parser.add_argument('-musicNumber', '--musicNumber', dest='musicNumber', type=int, default=None, help='musicNumber')
    # parser.add_argument('-productName', '--productName', dest='productName', type=str, default=None, help='productName')

    # 确保 file 参数能够接收复杂字符串
    params = vars(parser.parse_args())
    Process(**params).run()
