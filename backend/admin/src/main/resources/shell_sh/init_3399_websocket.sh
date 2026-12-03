#!/bin/sh
set -x
echo `python3 --version`
sudo apt-get install --reinstall python3-pip
echo "start init websocket"
sudo pip3 install -i https://pypi.tuna.tsinghua.edu.cn/simple websockify
echo "init finish"
