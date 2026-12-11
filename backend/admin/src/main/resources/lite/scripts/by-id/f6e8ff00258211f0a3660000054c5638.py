# -*- coding: utf-8 -*-
# @Time      ： 2024-01-20 16:22:23
# @Author    ： author
# @File      :  main.py
import json
import os
import re
import subprocess
import sys
import time
import base64
import random
import logging
import argparse
import datetime
import requests
import traceback
import cv2 as cv
import numpy as np
import pyotp
import stat
from io import BytesIO
from appium import webdriver
from abc import abstractmethod
from datetime import timedelta
from PIL import Image, ImageDraw, ImageFont
from appium.webdriver.common.touch_action import TouchAction
from selenium.common.exceptions import NoSuchElementException, WebDriverException, InvalidSessionIdException, \
    InvalidElementStateException
from appium import webdriver
from datetime import datetime
from appium.webdriver.common.appiumby import AppiumBy
from requests_toolbelt.multipart.encoder import MultipartEncoder
from selenium.webdriver.support.ui import WebDriverWait
from selenium.common.exceptions import TimeoutException
from selenium.webdriver.support.ui import WebDriverWait
from selenium.webdriver.common.by import By
from selenium.webdriver.support import expected_conditions as EC
import redis

logging.basicConfig(level=logging.INFO,
                    format='%(asctime)s - %(filename)s[line:%(lineno)d] - %(levelname)s: %(message)s')
logger = logging

APP = "INS"

app_package_map = {
    "INS": ("com.instagram.android", "com.instagram.android.activity.MainTabActivity")
}

screen_ret_path = "/tmp/mng_screenshot"


class AppiumOperate():

    def __init__(self, **kwargs):
        self.appium_url = kwargs.get("appium_url")
        self.deviceName = kwargs.get("deviceName")
        self.systemPort = kwargs.get("systemPort")
        self.adbPort = kwargs.get("adbPort")
        self.platformVersion = kwargs.get("platformVersion")

        self.text = kwargs.get("text")
        self.taskId = kwargs.get("taskId")

        self.app_package_info = app_package_map[APP]
        # self.deviceName = deviceName
        # self.systemPort = systemPort
        # self.adbPort = adbPort
        # self.platformVersion = platformVersion
        # self.appium_url = appium_url
        self.wait = 1
        self.retry_times = 3
        self.failure_count = 0
        self.initdone = False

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
        self.driver = webdriver.Remote(self.appium_url, desired_caps)
        scree_size = self.driver.get_window_size()
        self.screen_width = scree_size['width']
        self.screen_height = scree_size['height']

    def quit_with_error(self, signum, frame):
        if signum:
            print("Interrupted", level="error")
            logger.error("Interrupted")
            print("Interrupted")
        else:
            print("Error occurred", level="error")
            logger.error("Error occurred")
            print("Error occurred")
            # commit status to end
            self.change_status(-2)

        if self.initdone:
            self.clear_background()
            time.sleep(random.randint(0, 5))
            self.driver.quit()

        sys.exit()

    def change_status(self, num):
        print("%s report status:%s" % (self.deviceName, num))
        logger.info("%s report status:%s" % (self.deviceName, num))

    def clear_background(self):
        time.sleep(random.randint(0, 1))
        try:
            logger.info("Clear Background")
            print("Clear Background")
            self.driver.close_app()
            time.sleep(3)
            self.driver.press_keycode(3)
        except:
            pass

    def normal_end(self):
        self.change_status(2)
        self.clear_background()
        time.sleep(random.randint(0, 5))
        self.driver.quit()
        logger.info("Failure count: %s" % (self.failure_count))
        print("Failure count: %s" % (self.failure_count))
        print("End")

    def get_url(self, url):
        logger.info('open url')
        print(url)
        self.driver.get(url)

    def close_yt_ad(self):
        close_btn = self.find_ele_by_uiselector("new UiSelector().descriptionContains(\"關閉\")")
        if close_btn:
            close_btn.click()
            time.sleep(4)
        close_btn2 = self.find_ele_by_uiselector("new UiSelector().descriptionContains(\"不用了，謝謝\")")
        if close_btn2:
            close_btn2.click()
            time.sleep(4)

    def swipe_verticle_by_distance(self, distance, center=0.5, duration=2000):
        rnd1, rnd2 = random.randint(-5, 5), random.randint(-5, 5)

        departure_pix = int(self.screen_height * (center + 0.5 * distance))
        destination_pix = int(self.screen_height * (center - 0.5 * distance))

        # keep point in 0 to screen_height
        departure_pix = max(0, min(self.screen_height, departure_pix))
        destination_pix = max(0, min(self.screen_height, destination_pix))

        try:
            self.driver.swipe(0.5 * self.screen_width + rnd1, departure_pix,
                              0.5 * self.screen_width + rnd2, destination_pix, duration=duration)
            logger.info("Swipe from %s to %s" % (departure_pix, destination_pix))
            print("Swipe from %s to %s" % (departure_pix, destination_pix))
        except InvalidElementStateException:
            logger.warning("InvalidElementStateException")
            print("InvalidElementStateException")

    def find_ele(self, xpath, times=1):
        """
            使用xpath抓取元素
            避免找不到元素中斷腳本
            """
        while times:
            try:
                element = self.driver.find_elements(by=AppiumBy.XPATH, value=xpath)
                return element
            except NoSuchElementException:
                logger.info("No such element!")
            except KeyError:
                logger.info("No such element!")

            times -= 1
            if not times:
                return False

    def find_eles(self, xpath, times=1):
        """
        使用xpath抓取元素清單
        避免找不到元素中斷腳本
        """
        while times:
            try:
                element = self.driver.find_elements(by=AppiumBy.XPATH, value=xpath)
                return element
            except NoSuchElementException:
                logger.info("No such elements!")
            except KeyError:
                logger.info("No such elements!")
                time.sleep(3)

            times -= 1
            if not times:
                return []

    def find_ele_by_uiselector(self, rule, times=1):
        """
        使用uiselector抓取元素
        避免找不到元素中斷腳本
        """
        while times:
            try:
                element = self.driver.find_element_by_android_uiautomator(rule)
                return element
            except NoSuchElementException:
                logger.info("No such element! '%s'" % rule)
                print("No such element! '%s'" % rule)
            except KeyError:
                logger.info("No such element! '%s'" % rule)
                print("No such element! '%s'" % rule)

            times -= 1
            if not times:
                False

    def find_eles_by_uiselector(self, rule, times=1):
        """
        使用uiselector抓取元素清單
        避免找不到元素中斷腳本
        """
        while times:
            try:
                element = self.driver.find_elements_by_android_uiautomator(
                    rule)
                return element
            except NoSuchElementException:
                logger.info("No such element! '%s'" % rule)
                print("No such element! '%s'" % rule)
            except KeyError:
                logger.info("No such element! '%s'" % rule)
                print("No such element! '%s'" % rule)

            times -= 1
            if not times:
                return []

    def open_floder(self):
        """
        開啟explorer
        """
        self.driver.start_activity('com.actions.explorer',
                                   'com.actions.explorer.Main')

        ele = self.find_ele_by_uiselector(
            "new UiSelector().text(\"DCIM\")")
        ele.click()
        time.sleep(2)
        ele = self.find_ele_by_uiselector(
            "new UiSelector().text(\"Camera\")")
        ele.click()
        time.sleep(2)

    def file_delete_on_device(self, file_name):
        """
        從explorer 刪除檔案
        """
        file_ele = self.find_ele_by_uiselector(
            "new UiSelector().text(\"%s\")" % file_name)

        # check file is exist
        if file_ele:
            actions = TouchAction(self.driver)
            actions.long_press(file_ele)
            actions.perform()
            ele = self.find_ele_by_uiselector(
                "new UiSelector().textMatches(\"刪除|Delete File\")")
            ele.click()
            time.sleep(2)
            ele = self.find_ele_by_uiselector(
                "new UiSelector().textMatches(\"刪除|Delete\")")
            ele.click()
            time.sleep(2)
        else:
            logger.warning("not found file:%s" % file_name)
            print("not found file:%s" % file_name)

    def long_press(self, x, y, duration=1000):
        actions = TouchAction(self.driver)
        actions.long_press(None, x, y, duration)
        actions.perform()

    def find_picture_location(self, target_img, threshold=0.8, cut_img=None):
        screenshot = self.driver.get_screenshot_as_base64()
        img = cv.imdecode(np.fromstring(base64.b64decode(screenshot), np.uint8), cv.IMREAD_COLOR)
        if cut_img:
            img = cv.cvtColor(img, cv.COLOR_BGR2GRAY)[cut_img[0]:cut_img[1], cut_img[2]:cut_img[3]]
        else:
            img = cv.cvtColor(img, cv.COLOR_BGR2GRAY)
        res = cv.matchTemplate(img, target_img, cv.TM_CCOEFF_NORMED)
        loc = np.where(res >= threshold)
        for pt in zip(*loc[::-1]):
            logger.info(f"Find target img {str(pt)}")
            print(f"Find target img {str(pt)}")
            return int(pt[0]), int(pt[1])
        logger.info("Not found target img")
        print("Not found target img")

    def find_text_in_img(self, text, font_size, threshold=0.5, cut_img=None, bitwise_not=False):
        image = Image.new(mode='RGB', size=(self.screen_width, self.screen_height), color=(255, 255, 255))
        draw = ImageDraw.Draw(image)
        path = os.path.dirname(os.path.abspath(__file__))
        english_font = ImageFont.truetype(path + '/DroidSansRegular.ttf', size=font_size)
        chinese_font = ImageFont.truetype(path + '/DroidSansFallback.ttf', size=font_size)

        # define the x and y coordinates to start drawing the text
        x, y = (0, 0)
        # loop through each character in the text string
        for char in text:
            # select font
            font = english_font if ord(char) < 128 else chinese_font
            # get the size of the character in pixels
            char_width, char_height = draw.textsize(char, font=font)
            # draw the character on the image
            if ord(char) < 128:
                draw.text((x, y + 2), char, fill=(0, 0, 0), font=font)
            else:
                draw.text((x, y - 1), char, fill=(0, 0, 0), font=font)
            # move the drawing position to the right for the next character
            x += char_width

        # Crop the image to the size of the text
        target = image.crop((0, 0, x, char_height))
        # Transform the image to a numpy array
        # Convert the image to grayscale
        target = cv.cvtColor(np.array(target), cv.COLOR_BGR2GRAY)
        if bitwise_not:
            cv.bitwise_not(target, target)

        # get screenshot
        screenshot = self.driver.get_screenshot_as_base64()
        img = cv.imdecode(np.fromstring(base64.b64decode(screenshot), np.uint8), cv.IMREAD_COLOR)
        if cut_img:
            screenshot = cv.cvtColor(img, cv.COLOR_BGR2GRAY)[cut_img[0]:cut_img[1], cut_img[2]:cut_img[3]]
        else:
            screenshot = cv.cvtColor(img, cv.COLOR_BGR2GRAY)

        # matchTemplate
        res = cv.matchTemplate(screenshot, target, cv.TM_CCOEFF_NORMED)
        loc = np.where(res >= threshold)

        for pt in zip(*loc[::-1]):
            logger.info(f"Found {text} at {pt}")
            print(f"Found {text} at {pt}")
            # draw a rectangle around the text
            return int(pt[0]), int(pt[1])

        logger.info(f"Could not find {text}")
        print(f"Could not find {text}")
        return

    def run(self):
        while self.retry_times:

            # quit previous driver
            try:
                if self.initdone:
                    self.driver.quit()
            except InvalidSessionIdException:
                pass

            # init driver
            try:
                self.moments_conf()
            except KeyboardInterrupt:
                logger.warning("Keyboard interrupt!")
                print("Keyboard interrupt!")
                sys.exit()
            except WebDriverException as e:
                logger.warning(e)
                print("啟動失敗")
                print(traceback.format_exc())
                if self.retry_times == 1:
                    sys.exit(1)
                else:
                    self.change_status(-1)
                    logger.error("Driver init error")
                    self.retry_times -= 1
                    self.flag_retry = True
                    self.failure_count += 1
                    time.sleep(50)
                    continue

            logger.info("Init driver done!")
            print("Init driver done!")
            self.change_status(1)
            self.initdone = True
            time.sleep(5)

            try:
                ret = self.script()
            except KeyboardInterrupt:
                logger.warning("Keyboard interrupt!")
                print("Keyboard interrupt!")
                sys.exit()
            except Exception:
                logger.info(traceback.format_exc())
                print(traceback.format_exc())
                ret = -1

            # to normal end
            if ret == 0:
                self.screen_capture()
                logger.info("Success")
                print("Success")
                break
            # retry
            elif ret == -2 or self.retry_times == 1:
                logger.info("Failed")
                print("Failed")
                self.screen_capture()
                sys.exit(1)
            else:
                if self.driver:
                    self.screen_capture()
                self.change_status(-1)
                logger.error("script error!")
                print("script error!")
                self.failure_count += 1
                self.retry_times -= 1
                self.flag_retry = True
                time.sleep(60)

        self.normal_end()

    def screen_capture(self):
        try:
            if not os.path.exists(screen_ret_path):
                os.mkdir(screen_ret_path)
            screenshot_base64 = self.driver.get_screenshot_as_base64()
            image_data = base64.b64decode(screenshot_base64)
            image = Image.open(BytesIO(image_data))
            image.save(os.path.join(screen_ret_path, "{}.png".format(self.taskId)), "PNG")
        except Exception:
            logger.error("Save Screen Error!")
            logger.error(traceback.format_exc())

    def quit(self):
        try:
            self.driver.close_app()
            self.home()
            self.driver.quit()
        except:
            print("Appium Session Quit!")

    def home(self):
        try:
            self.driver.press_keycode(3)
        except:
            print("Appium Session Quit!")

    def find_element_and_send_keys(self, rule, text, log_fail_name="", sleep_time=None):
        """
        send keys to element
        :param rule: uiselector rule
        :param text: send keys
        :param name: element name for error log
        :param sleep_time: sleep time (default: 3~5)
        """
        element = self.find_ele(rule)
        if element:
            element.send_keys(text)
            if sleep_time is not None:
                time.sleep(sleep_time)
            else:
                time.sleep(random.uniform(3, 5))
            return True

        return False

    @abstractmethod
    def script(self):
        pass


class Process(AppiumOperate):
    def script(self):
        time.sleep(1 * random.uniform(1, 1.5))
        return self.ins_sync()

    def _swipe(self, max_times=2):
        for i in range(random.randint(1, max_times)):
            rnd = random.random()
            self.driver.swipe(182 + 15 * rnd, 500 + 15 * rnd,
                              182 + 15 * rnd, 182 + 5 * rnd)
            time.sleep(random.uniform(1, 3))

    def calc_login_code(self, twofa):
        totp = pyotp.TOTP(twofa)
        login_code = totp.now()
        logger.info("Login Code:", login_code)
        print("Login Code:", login_code)
        return login_code

    def adb_connect(self):
        try:
            command = f"adb connect {self.deviceName}"
            logger.info("adb指令:" + command)
            result = subprocess.run(command, shell=True, check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
            if "connected" in result.stdout.decode('utf-8'):
                return True
            else:
                logger.error("ADB连接失败")
                return False
        except subprocess.CalledProcessError as e:
            logger.error(f"ADB连接异常: {e.stderr.decode('utf-8')}")
            return False

    def take_screenshot(self, save_path=None):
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

            self.adb_connect()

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

    def ins_sync(self):
        logger.info("ins")
        time.sleep(1 * random.randint(1, 2))
        # 点击主页
        profile_btn = self.find_ele('//android.widget.ImageView[@resource-id="com.instagram.android:id/tab_avatar"]')

        if isinstance(profile_btn, list) and len(profile_btn) > 0:
            profile_btn = profile_btn[0]
        else:
            profile_btn = None

        if profile_btn:
            logger.info("点击profile_btn按钮")
            profile_btn.click()
            logger.info("点击完成")
        else:
            logger.error("profile_btn按钮没有找到")
            return -1

        time.sleep(1 * random.randint(1, 3))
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
        url = "http://172.25.1.232:8889/social/aigc/ocr/ins/statistics"

        # 构建包含参数的完整URL
        full_url = url + "?insStatisticsImg=http://172.25.1.239:9000/social-media/" + \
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

                profileInfo = result['data']['insStatisticsInfo']
                # 连接到本地Redis实例
                r = redis.Redis(host='172.25.1.238', port=6379, db=0)
                # 设置键值对
                # 构造数据并添加 @class 字段
                profileInfo_with_class = {"@class": "java.lang.Object", **profileInfo}
                profileInfo_json = json.dumps(profileInfo_with_class, ensure_ascii=False)
                r.set(f'ocr_ins:{device}:profileInfo', profileInfo_json)
                logger.info(f"已保存到Redis: {profileInfo}")
            else:
                logger.error(f"接口调用失败，状态码：{response.status_code}")
                logger.error(f"返回内容：{response.text}")
                return -1
        except requests.RequestException as e:
            logger.error(f"请求发生异常：{e}")
            return -1

        return 0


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
