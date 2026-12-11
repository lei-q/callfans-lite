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
import os
import stat
import json
import redis
import requests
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

APP = "Chrome"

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
        # 标题
        self.title = kwargs.get("title")
        # 文本
        self.text = kwargs.get("text")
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
                return files[0].get('fileName', '')
            elif isinstance(files, dict):
                return files.get('fileName', '')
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
                return result[0].get('fileName', '') if result else ''
            except Exception as e:
                logger.error(f"解析 file 字符串时出错: {e}")
                return ''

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
                logger.error(f"同步数据逻辑异常: {e}")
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
           # subprocess.run(f'adb -P {self.adbPort} -s {self.deviceName} shell wm size reset')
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

    def take_screenshot(self):
        try:

            screenshot_path = "/home/swift/pic"
            if not os.path.exists(screenshot_path):
                try:
                    os.makedirs(screenshot_path)
                    # 尝试更改目录权限
                    os.chmod(screenshot_path, stat.S_IRWXU | stat.S_IRWXG | stat.S_IRWXO)
                except PermissionError:
                    logger.error("没有权限创建目录: {}".format(screenshot_path))
                    raise

                # 获取当前时间的时间戳
            timestamp = int(time.time())
            imgName = f'ocr_{timestamp}.png'

            logger.info("正在截图...")
            subprocess.run(['adb', "-s", self.deviceName, "shell", f'screencap -p /sdcard/{imgName}'])
            # 打印adb指令
            logger.info(f'adb -s {self.deviceName} shell screencap -p /sdcard/{imgName}')
            logger.info("截图已保存到设备")

            time.sleep(0.5)

            logger.info("开始拉取图片")
            subprocess.run(['adb', "-s", self.deviceName, "pull", f'/sdcard/{imgName}', screenshot_path])
            # 打印adb指令
            logger.info(f'adb -s {self.deviceName} pull /sdcard/{imgName} {screenshot_path}')
            logger.info("截图已保存到本地")

            print("截图已成功保存到:", screenshot_path)
            return screenshot_path, imgName
        except Exception as e:
            print(f"截图保存出现异常: {str(e)}")
            return None

    def upload_to_minio(self, image_path):
        # 上传到minio
        url = 'http://172.25.1.232:8889/social/oss/upload'

        # 打开文件并准备上传
        files = {"file": (image_path[1], open(image_path[0] + "/" + image_path[1], 'rb'), "image/png")}

        response = requests.post(url=url, files=files)

        # 检查响应
        if response.status_code == 200:
            logger.info("文件上传成功")
            return response.json()
        else:
            logger.error(f"文件上传失败，状态码: {response.status_code}")
            logger.error(response.text)
            raise Exception("文件上传失败")


class Process(AppiumOperate):
    def script(self):

        self.switch_web_desk()

    def switch_web_desk(self):
        logger.info('跳转youtube网页端')
        self.driver.get("https://www.youtube.com/?app=desktop")
        logger.info('进入 youtube 桌面版')
        time.sleep(1 * random.randint(1, 3))

        # more_btn = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
        #                               value='new UiSelector().resourceId("com.android.chrome:id/menu_button")',
        #                               set_wait=(True, 5), no_such_element_except=(True, "无法点击更多按钮"))
        # more_btn[0].click()
        # time.sleep(1 * random.randint(1, 3))
        #
        # # 判断当前是 "Turn on" 还是 "Turn off"
        # turn_on_element = self.find_elements(
        #     by=AppiumBy.XPATH,
        #     value='//android.widget.TextView[@content-desc="Turn on Request desktop site"]')
        #
        # turn_off_element = self.find_elements(
        #     by=AppiumBy.XPATH,
        #     value='//android.widget.TextView[@content-desc="Turn off Request desktop site"]')
        #
        # if turn_on_element:
        #     logger.info("检测到 'Turn on'，即将点击开启桌面模式")
        #     turn_on_element[0].click()
        # elif turn_off_element:
        #     logger.info("检测到 'Turn off'，已处于桌面模式，返回上一级")
        #     self.driver.back()
        # else:
        #     raise ProcessException("未找到 'Turn on/off Request desktop site' 按钮")
        #
        # logger.info("成功切换到网页端")
        time.sleep(3 * random.randint(2, 3))

        # 等待头像按钮出现，最多等3分钟
        timeout = 180  # 3分钟
        start_time = time.time()

        avatar_btn = None
        while True:
            try:
                avatar_btn = self.find_elements(
                    by=AppiumBy.ANDROID_UIAUTOMATOR,
                    value='new UiSelector().resourceId("img")',
                    set_wait=(True, 5),
                    no_such_element_except=(False, "")
                )
                if avatar_btn:
                    logger.info('找到头像按钮')
                    avatar_btn[0].click()
                    logger.info('点击头像按钮成功')
                    break  # 成功找到并点击，跳出循环
            except Exception as e:
                logger.warning(f'查找头像按钮时发生异常: {e}')

            # 判断是否超时
            elapsed_time = time.time() - start_time
            if elapsed_time > timeout:
                logger.error("等待头像按钮超过3分钟，自动退出")
                raise ProcessException("无法找到头像按钮", interrupted=True)

            logger.info(f"未找到头像按钮，继续等待页面加载... 已等待 {int(elapsed_time)} 秒")
            time.sleep(5)

        studio_btn = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                        value='new UiSelector().text("YouTube Studio")',
                                        set_wait=(True, 5), no_such_element_except=(True, "无法点击studio按钮"))
        logger.info('点击studio按钮')
        studio_btn[0].click()
        logger.info('点击studio按钮成功')
        time.sleep(3 * random.randint(1, 3))

        # 等待 Analytics 按钮出现，最多等3分钟
        timeout = 180  # 3分钟
        start_time = time.time()

        analytics_btn = None
        while True:
            try:
                analytics_btn = self.find_elements(
                    by=AppiumBy.ANDROID_UIAUTOMATOR,
                    value='new UiSelector().resourceId("menu-paper-icon-item-2")',
                    set_wait=(True, 5),
                    no_such_element_except=(False, "")
                )
                if analytics_btn:
                    logger.info('找到详情按钮')
                    analytics_btn[0].click()
                    logger.info('点击详情按钮成功')
                    break  # 成功找到并点击，跳出循环
            except Exception as e:
                logger.warning(f'查找详情按钮时发生异常: {e}')

            # 判断是否超时
            elapsed_time = time.time() - start_time
            if elapsed_time > timeout:
                logger.error("等待详情按钮超过3分钟，自动退出")
                raise ProcessException("无法找到详情按钮", interrupted=True)

            logger.info(f"未找到详情按钮，继续等待... 已等待 {int(elapsed_time)} 秒")
            time.sleep(5)  # 每5秒检查一次

        time.sleep(3 * random.randint(1, 3))

        timeout = 180  # 超时时间：3分钟
        start_time = time.time()

        see_more_btn = None
        while True:
            try:
                see_more_btn = self.find_elements(
                    by=AppiumBy.ANDROID_UIAUTOMATOR,
                    value='new UiSelector().resourceId("see-more-button").instance(0)',
                    set_wait=(False, 0),
                    no_such_element_except=(False, "")
                )
                if see_more_btn:
                    logger.info('找到 see-more-button')
                    see_more_btn[0].click()
                    logger.info('点击 see-more-button 成功')
                    break  # 成功找到并点击，跳出循环
            except Exception as e:
                logger.warning(f'查找 see-more-button 时发生异常: {e}')

            # 判断是否超时
            elapsed_time = time.time() - start_time
            if elapsed_time > timeout:
                logger.error("等待 see-more-button 超时超过3分钟")
                raise ProcessException("无法找到 see-more-button", interrupted=True)

            logger.info(f"未找到 see-more-button，继续等待页面加载... 已等待 {int(elapsed_time)} 秒")
            time.sleep(5)  # 每5秒检查一次
        time.sleep(2 * random.randint(1, 3))

        # 选择日期
        date_btn = self.find_elements(by=AppiumBy.XPATH,
                                      value='(//android.view.View[@resource-id="picker-trigger"])[2]',
                                      set_wait=(True, 5), no_such_element_except=(True, "无法点击日期按钮"))
        date_btn[0].click()
        logger.info('点击日期按钮成功')
        time.sleep(1 * random.randint(1, 2))

        life_time_btn = self.find_elements(by=AppiumBy.ANDROID_UIAUTOMATOR,
                                           value='new UiSelector().resourceId("text-item-4")',
                                           set_wait=(True, 5), no_such_element_except=(True, "无法点击时间按钮"))
        life_time_btn[0].click()
        logger.info('点击时间按钮成功')
        time.sleep(1 * random.randint(1, 2))

        # 截图
        screenshot = self.take_screenshot()
        time.sleep(3)
        logger.info("截图名称:" + screenshot[0] + '/' + screenshot[1])
        # 上传到minio
        logger.info("开始上传到minio")
        minio = self.upload_to_minio(screenshot)
        logger.info("上传minio之后的结果:" + str(minio))

        print(f'上传minio之后的结果: {minio}')
        print(f'上传minio之后,返回的类型: {type(minio)}')
        # 调用ocr
        url = "http://172.25.1.232:8889/social/aigc/ocr/ytb/statistics"

        # 构建包含参数的完整URL
        full_url = url + "?ytbStatisticsImg=http://172.25.1.239:9000/social-media/" + \
                   minio['data']['fileUrl'].split('/')[-1]
        print(f'ocr完整的请求地址：{full_url}')

        try:
            device = self.deviceName.split(':')[0]
            logger.info("设备ip:" + device)
            # 发起GET请求
            response = requests.get(full_url)
            # 判断请求是否成功（状态码为200表示成功）
            if response.status_code == 200:
                # 获取接口返回的内容
                result = response.json()
                print("接口调用成功，返回内容如下：")
                logger.info("result{}", result)
                print(result)

                profileInfo = result['data']['ytbStatisticsInfo']
                # 连接到本地Redis实例
                r = redis.Redis(host='172.25.1.238', port=6379, db=2)
                # 设置键值对
                # 构造数据并添加 @class 字段
                profileInfo_with_class = {"@class": "java.lang.Object", **profileInfo}
                profileInfo_json = json.dumps(profileInfo_with_class, ensure_ascii=False)
                r.set(f'ocr_ytb:{device}:profileInfo', profileInfo_json)
                logger.info(f"已保存到Redis: {profileInfo}")
            else:
                logger.error(f"接口调用失败，状态码：{response.status_code}")
                logger.error(f"返回内容：{response.text}")
                return -1
        except requests.RequestException as e:
            logger.error(f"请求发生异常：{e}")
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
    params = vars(parser.parse_args())
    Process(**params).run()
