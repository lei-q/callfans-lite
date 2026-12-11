# -*- coding: utf-8 -*-
# @Time      ： 2024-01-20 16:22:23
# @Author    ： author
# @File      :  main.py
import os
import re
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
from io import BytesIO
from appium import webdriver
from abc import abstractmethod
from datetime import timedelta
from PIL import Image, ImageDraw, ImageFont
from appium.webdriver.common.touch_action import TouchAction
from selenium.common.exceptions import NoSuchElementException, WebDriverException, InvalidSessionIdException, \
    InvalidElementStateException
from appium import webdriver
from appium.webdriver.common.appiumby import AppiumBy
from selenium.webdriver.support.ui import WebDriverWait
from selenium.common.exceptions import TimeoutException
from selenium.webdriver.support.ui import WebDriverWait
from selenium.webdriver.common.by import By
from selenium.webdriver.support import expected_conditions as EC

logging.basicConfig(level=logging.INFO,
                    format='%(asctime)s - %(filename)s[line:%(lineno)d] - %(levelname)s: %(message)s')
logger = logging

APP = "YOUTUBE"

app_package_map = {
    "TWITTER": ("com.twitter.android", "com.twitter.app.main.MainActivity"),
    "TWITTER": ("com.twitter.android", ".StartActivity"),
    "FACEBOOK": ("com.facebook.katana", ".activity.FbMainTabActivity"),
    "FACEBOOK": ("com.facebook.katana", "com.facebook.katana.activity.FbMainTabActivity"),
    "YOUTUBE": ("com.google.android.youtube", "com.google.android.apps.youtube.app.WatchWhileActivity"),
    "TIKTOK": ("com.ss.android.ugc.trill", "com.ss.android.ugc.aweme.main.MainActivity")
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
        self.userName = kwargs.get('userName')
        self.nickName = kwargs.get('nickName')
        self.profile = kwargs.get('profile')
        self.accountType = kwargs.get('accountType')
        self.location = kwargs.get('location')
        self.email = kwargs.get('email')
        self.image = kwargs.get('image')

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
        time.sleep(3 * random.uniform(1, 1.5))
        return self.twitter_update_profile()

    def _swipe(self, max_times=2):
        for i in range(random.randint(1, max_times)):
            rnd = random.random()
            self.driver.swipe(182 + 15 * rnd, 500 + 15 * rnd,
                              182 + 15 * rnd, 182 + 5 * rnd)
            time.sleep(random.uniform(1, 3))

    def calc_login_code(self, twofa):
        import pyotp
        totp = pyotp.TOTP(twofa)
        login_code = totp.now()
        logger.info("Login Code:", login_code)
        print("Login Code:", login_code)
        return login_code

    def twitter_update_profile(self):

        try:
            # 点击本人
            mine_btn = self.find_ele('//android.widget.TextView[@text="You"]')
            if isinstance(mine_btn, list) and len(mine_btn) > 0:
                mine_btn = mine_btn[0]
            else:
                mine_btn = None

            if mine_btn:
                logger.info('点击头像按钮')
                mine_btn.click()
            else:
                logger.info('未找到头像按钮')
                return -1

            time.sleep(3 * random.uniform(1, 1.5))

            # 点击头像
            avatar_btn = self.find_ele(
                '(//android.support.v7.widget.RecyclerView[@resource-id="com.google.android.youtube:id/results"]/android.view.ViewGroup/android.view.ViewGroup/)[1]')
            if isinstance(avatar_btn, list) and len(avatar_btn) > 0:
                avatar_btn = avatar_btn[0]
            else:
                avatar_btn = None

            if avatar_btn:
                logger.info('点击头像')
                avatar_btn.click()
            else:
                logger.info('未找到头像')
                return -1

            time.sleep(3 * random.uniform(1, 1.5))

            # 点击 editProfile 按钮
            edit_profile_btn = self.find_ele(
                '//android.view.ViewGroup[@content-desc="Edit Channel"]/android.widget.ImageView')

            if isinstance(edit_profile_btn, list) and len(edit_profile_btn) > 0:
                edit_profile_btn = edit_profile_btn[0]
            else:
                edit_profile_btn = None

            if edit_profile_btn:
                logger.info('点击编辑按钮')
                edit_profile_btn.click()
            else:
                logger.info('未找到编辑按钮')
                return -1

            time.sleep(3 * random.uniform(1, 1.5))

            # 点击头像
            if self.image:
                avatar_btn = self.find_ele(
                    '//android.view.ViewGroup[@content-desc="Update profile photo"]/android.widget.ImageView')
                if isinstance(avatar_btn, list) and len(avatar_btn) > 0:
                    avatar_btn = avatar_btn[0]
                else:
                    avatar_btn = None

                if avatar_btn:
                    logger.info('点击头像')
                    avatar_btn.click()
                else:
                    logger.info('未找到头像')
                    return -1

                time.sleep(3 * random.uniform(1, 1.5))

                # 选择本地图库
                gallery_btn = (self.find_ele('//android.widget.TextView[@text="Gallery"]') or
                               self.find_ele(
                                   '//android.widget.TextView[@resource-id="com.google.android.youtube:id/photo_picker_button_text"]'))
                if isinstance(gallery_btn, list) and len(gallery_btn) > 0:
                    gallery_btn = gallery_btn[0]
                else:
                    gallery_btn = None

                if gallery_btn:
                    logger.info('点击图库')
                    gallery_btn.click()
                else:
                    logger.info('未找到图库')
                    return -1

                time.sleep(3 * random.uniform(1, 1.5))

                # 点击更多按钮
                more_btn = self.find_ele('//android.widget.ImageButton[@content-desc="Show roots"]')
                if isinstance(more_btn, list) and len(more_btn) > 0:
                    more_btn = more_btn[0]
                else:
                    more_btn = None

                if more_btn:
                    logger.info('点击更多按钮')
                    more_btn.click()
                else:
                    logger.info('未找到更多按钮')
                    return -1

                time.sleep(3 * random.uniform(1, 1.5))

                # 选择手机
                phone_btn = (self.find_ele('(//android.widget.ImageView[@resource-id="android:id/icon"])[4]') or
                             self.find_ele(
                                 '(//android.widget.ListView[@resource-id="com.android.documentsui:id/roots_list"]/android.widget.LinearLayout)[4]'))
                if isinstance(phone_btn, list) and len(phone_btn) > 0:
                    phone_btn = phone_btn[0]
                else:
                    phone_btn = None

                if phone_btn:
                    logger.info('点击手机')
                    phone_btn.click()
                else:
                    logger.info('未找到手机')
                    return -1

                time.sleep(3 * random.uniform(1, 1.5))

                # 点击picture 按钮
                picture_btn = (self.find_ele('//android.widget.TextView[@text="Pictures"]') or
                               self.find_ele(
                                   '//android.widget.TextView[@resource-id="android:id/title"]'))

                if isinstance(picture_btn, list) and len(picture_btn) > 0:
                    picture_btn = picture_btn[0]
                else:
                    picture_btn = None

                if picture_btn:
                    logger.info('点击picture')
                    picture_btn.click()
                else:
                    logger.info('未找到picture')
                    return -1

                time.sleep(3 * random.uniform(1, 1.5))

                # 展示更多按钮
                list_view_btn = self.find_ele('//android.widget.TextView[@content-desc="List view"]')
                if isinstance(list_view_btn, list) and len(list_view_btn) > 0:
                    list_view_btn = list_view_btn[0]
                else:
                    list_view_btn = None

                if list_view_btn:
                    logger.info('点击展示更多按钮')
                    list_view_btn.click()
                else:
                    logger.info('展示更多按钮没有找到')
                    return -1

                time.sleep(3 * random.uniform(1, 1.5))

                # 选择图片
                array = self.pics.split(",")
                for pic in array:
                    logger.info("已选择的图片按逗号拆分：%s" % pic)
                    pic = pic.split("/")[-1]
                    if 'filename' in pic:
                        prefix = "filename="
                        lastfix = "&"
                        pattern = rf"{prefix}(.*?)(?={lastfix}|$)"
                        logging.info("正则表达式：%s", pattern)
                        match = re.search(pattern, pic)
                        if match:
                            # 获取捕获组中的内容
                            pic = match.group(1)
                            logging.info("截取的内容：%s", pic)
                        else:
                            logging.info("未匹配到文件名称")

                    # 下滑寻找并选中图片
                    logger.info("下滑寻找并选中图片...")
                    logger.info("图片的 uiSelector: %s" % "new UiSelector().text(\"" + pic + "\")")
                    pic_select = self.find_ele_by_uiselector("new UiSelector().text(\"" + pic + "\")")
                    now = dt.now()
                    while not pic_select and self.check_endtime(now):
                        # 向下滑动屏幕
                        self.swipe_verticle_by_distance(random.uniform(0.3, 0.5))
                        time.sleep(1 * random.uniform(1, 1.5))
                        pic_select = self.find_ele_by_uiselector("new UiSelector().text(\"" + pic + "\")")
                        time.sleep(3 * random.uniform(1, 1.5))

                    # 找到目标图片后单击选中
                    logger.info("找到目标图片后单击选中...")
                    if pic_select:
                        pic_select.click()
                        time.sleep(4 * random.uniform(1, 1.5))

                    # 点击使用头像
                    logger.info("点击使用头像...")
                    use_btn = (self.find_ele('//android.widget.TextView[@text="Use"]') or
                               self.find_ele('//android.widget.TextView[@resource-id="com.twitter.android:id/done"]'))
                    if isinstance(use_btn, list) and len(use_btn) > 0:
                        use_btn = use_btn[0]
                    else:
                        use_btn = None

                    if use_btn:
                        logger.info('点击使用头像')
                        use_btn.click()
                    else:
                        logger.info('未找到使用头像按钮')
                        return -1

                    # 点击保存头像
                    logger.info("点击保存头像...")
                    save_btn = (self.find_ele('//android.widget.Button[@text="Save as profile picture"]') or
                                self.find_ele(
                                    '//android.widget.Button[@resource-id="com.google.android.youtube:id/photo_picker_accept_button"]'))
                    if isinstance(save_btn, list) and len(save_btn) > 0:
                        save_btn = save_btn[0]
                    else:
                        save_btn = None

                    if save_btn:
                        logger.info('点击保存头像')
                        save_btn.click()
                    else:
                        logger.info('未找到保存头像按钮')
                        return -1

                    time.sleep(3 * random.uniform(1, 1.5))

            # 点击name 按钮
            if self.userName:
                name_btn = self.find_ele('//android.view.ViewGroup[@content-desc="Edit name"]')
                if isinstance(name_btn, list) and len(name_btn) > 0:
                    name_btn = name_btn[0]
                else:
                    name_btn = None

                if name_btn:
                    logger.info('点击name按钮')
                    name_btn.click()
                else:
                    logger.info('未找到name按钮')
                    return -1

                time.sleep(3 * random.uniform(1, 1.5))

                # 点击清除按钮
                clear_btn = self.find_ele(
                    '(/hierarchy/android.widget.FrameLayout/android.widget.FrameLayout/android.view.ViewGroup/android.widget.LinearLayout/android.support.v7.widget.RecyclerView/android.view.ViewGroup/android.view.ViewGroup)[1]')
                if isinstance(clear_btn, list) and len(clear_btn) > 0:
                    clear_btn = clear_btn[0]
                else:
                    clear_btn = None

                if clear_btn:
                    logger.info('点击清除按钮')
                    clear_btn.click()
                else:
                    logger.info('未找到清除按钮')
                    return -1

                time.sleep(3 * random.uniform(1, 1.5))

                # name输入框
                name_textbox = self.find_ele(
                    '/hierarchy/android.widget.FrameLayout/android.widget.FrameLayout/android.view.ViewGroup/android.widget.LinearLayout/android.support.v7.widget.RecyclerView/android.view.ViewGroup/android.view.ViewGroup')
                if isinstance(name_textbox, list) and len(name_textbox) >= 0:
                    name_textbox = name_textbox[0]
                else:
                    name_textbox = None

                if name_textbox:
                    logger.info('输入nickName')
                    name_textbox.send_keys(self.nickName)
                else:
                    logger.info('未找到name输入框')
                    return -1

                time.sleep(3 * random.uniform(1, 1.5))

                # 点击保存
                save_btn2 = self.find_ele('//android.view.ViewGroup[@content-desc="Save"]')
                if isinstance(save_btn2, list) and len(save_btn2) > 0:
                    save_btn2 = save_btn2[0]
                else:
                    save_btn2 = None

                if save_btn2:
                    logger.info('点击保存')
                    save_btn2.click()
                else:
                    logger.info('未找到保存按钮')
                    return -1

                time.sleep(3 * random.uniform(1, 1.5))

                # 点击username按钮
                if self.nickName:
                    username_btn = self.find_ele('//android.view.ViewGroup[@content-desc="Edit handle"]')
                    if isinstance(username_btn, list) and len(username_btn) > 0:
                        username_btn = username_btn[0]
                    else:
                        username_btn = None

                    if username_btn:
                        logger.info('点击username按钮')
                        username_btn.click()
                    else:
                        logger.info('未找到username按钮')
                        return -1

                    # 删除输入框内容
                    logger.info('开始清除输入框内容')
                    input_element = self.find_ele(
                        '/hierarchy/android.widget.FrameLayout/android.widget.FrameLayout/android.view.ViewGroup/android.widget.LinearLayout/android.support.v7.widget.RecyclerView/android.view.ViewGroup/android.view.ViewGroup')
                    # 清除文本内容
                    if input_element:
                        input_element.clear()
                        logger.info('清除完成')
                    else:
                        logger.info('未找到输入框')
                        return -1

                    time.sleep(3 * random.uniform(1, 1.5))

                    # username输入框
                    username_textbox = self.find_ele(
                        '/hierarchy/android.widget.FrameLayout/android.widget.FrameLayout/android.view.ViewGroup/android.widget.LinearLayout/android.support.v7.widget.RecyclerView/android.view.ViewGroup/android.view.ViewGroup')
                    if isinstance(username_textbox, list) and len(username_textbox) > 0:
                        username_textbox = username_textbox[0]
                    else:
                        username_textbox = None

                    if username_textbox:
                        logger.info('输入username')
                        username_textbox.send_keys(self.userName)
                    else:
                        logger.info('未找到username输入框')
                        return -1

                    time.sleep(3 * random.uniform(1, 1.5))

                    # 点击save2按钮
                    save_btn3 = self.find_ele('//android.widget.Button[@content-desc="Save"]')
                    if isinstance(save_btn3, list) and len(save_btn3) > 0:
                        save_btn3 = save_btn3[0]
                    else:
                        save_btn3 = None

                    if save_btn3:
                        logger.info('点击save2按钮')
                        save_btn3.click()
                    else:
                        logger.info('未找到save2按钮')
                        return -1

                    time.sleep(3 * random.uniform(1, 1.5))

            # 点击description 简介
            if self.profile:
                description_btn = self.find_ele('//android.view.ViewGroup[@content-desc="Edit description"]')
                if isinstance(description_btn, list) and len(description_btn) > 0:
                    description_btn = description_btn[0]
                else:
                    description_btn = None

                if description_btn:
                    logger.info('点击bio简介')
                    description_btn.click()
                else:
                    logger.info('未找到bio按钮')
                    return -1

                time.sleep(3 * random.uniform(1, 1.5))

                # 点击清除按钮
                clear_btn2 = self.find_ele(
                    '//android.widget.RelativeLayout[@resource-id="com.google.android.youtube:id/element_layout"]/android.view.ViewGroup/android.view.ViewGroup/android.widget.ImageView')
                if isinstance(clear_btn2, list) and len(clear_btn2) > 0:
                    clear_btn2 = clear_btn2[0]
                else:
                    clear_btn2 = None

                if clear_btn2:
                    logger.info('点击清除按钮')
                    clear_btn2.click()
                else:
                    logger.info('未找到清除按钮')
                    return -1

                time.sleep(3 * random.uniform(1, 1.5))

                # bio输入框
                bio_textbox = self.find_ele(
                    '//android.widget.RelativeLayout[@resource-id="com.google.android.youtube:id/element_layout"]/android.view.ViewGroup/android.view.ViewGroup/android.widget.ImageView')
                if isinstance(bio_textbox, list) and len(bio_textbox) >= 0:
                    bio_textbox = bio_textbox[0]
                else:
                    bio_textbox = None

                if bio_textbox:
                    logger.info('输入description')
                    bio_textbox.send_keys(self.profile)
                else:
                    logger.info('未找到description输入框')
                    return -1

                time.sleep(3 * randcsom.uniform(1, 1.5))

                # 点击保存
                save_btn4 = self.find_ele(
                    '//android.view.ViewGroup[@resource-id="com.google.android.youtube:id/toolbar"]/android.support.v7.widget.LinearLayoutCompat')
                if isinstance(save_btn4, list) and len(save_btn4) > 0:
                    save_btn4 = save_btn2[0]
                else:
                    save_btn4 = None

                if save_btn4:
                    logger.info('点击save3按钮')
                    save_btn4.click()
                else:
                    logger.info('未找到save3按钮')
                    return -1
                time.sleep(3 * random.uniform(1, 1.5))
        except Exception as e:
            logger.error(e)
            return -1


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument('-j', '--job_id', dest='job_id', type=str, required=True, help='target job_id')
    parser.add_argument('-u', '--appium_url', dest='appium_url', type=str, help='target appium_url')
    parser.add_argument('-d', '--deviceName', dest='deviceName', type=str, help='target deviceName')
    parser.add_argument('-s', '--systemPort', dest='systemPort', type=str, help='target systemPort')
    parser.add_argument('-a', '--adbPort', dest='adbPort', type=str, help='target adbPort')
    parser.add_argument('-p', '--platformName', dest='platformName', type=str, help='target platformName')
    parser.add_argument('-ver', '--platformVersion', dest='platformVersion', type=str, help='target platformVersion')
    parser.add_argument('-v', '--variables', dest='variables', type=str, default='{}', help='target variables')
    parser.add_argument('-userName', '--userName', dest='userName', type=str, help='content userName')
    parser.add_argument('-nickName', '--nickName', dest='nickName', type=str, help='content nickName')
    parser.add_argument('-profile', '--profile', dest='profile', type=str, help='content profile')
    parser.add_argument('-accountType', '--accountType', dest='accountType', type=int, help='content accountType')
    parser.add_argument('-location', '--location', dest='location', type=str, help='content location')
    parser.add_argument('-email', '--email', dest='email', type=str, help='content email')
    parser.add_argument('-image', '--image', dest='image', type=str, help='content image')

    params = vars(parser.parse_args())
    Process(**params).run()
