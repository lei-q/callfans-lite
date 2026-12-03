import os
import sys
import subprocess
import logging
from typing import Tuple

# 配置日志
logging.basicConfig(
    level=logging.INFO,
    format='%(asctime)s - %(name)s - %(levelname)s - %(message)s'
)
logger = logging.getLogger(__name__)

def install_dependencies():
    """
    检查并安装依赖，使用国内镜像源
    """
    try:
        # 国内pip镜像源列表
        mirrors = [
            "https://mirrors.aliyun.com/pypi/simple/",
            "https://pypi.tuna.tsinghua.edu.cn/simple/",
            "https://pypi.douban.com/simple/"
        ]

        # 需要的依赖包（当前脚本使用的均为标准库，此处预留扩展）
        required_packages = []

        # 如果有依赖包需要安装
        for package in required_packages:
            try:
                __import__(package)
                logger.info(f"依赖包 {package} 已存在")
            except ImportError:
                logger.info(f"依赖包 {package} 缺失，开始安装...")
                # 尝试使用国内镜像源安装
                for mirror in mirrors:
                    install_cmd = f"{sys.executable} -m pip install {package} -i {mirror} --trusted-host {mirror.split('/')[2]}"
                    logger.info(f"使用镜像 {mirror} 安装: {install_cmd}")
                    result = subprocess.run(install_cmd, shell=True, capture_output=True, text=True)
                    if result.returncode == 0:
                        logger.info(f"依赖包 {package} 安装成功")
                        break
                else:
                    logger.error(f"依赖包 {package} 安装失败，请检查网络或手动安装")
                    return False
        return True
    except Exception as e:
        logger.error(f"安装依赖时出错: {str(e)}")
        return False

def switch_adb_user_operation(container_ip: str) -> Tuple[bool, str, str]:
    """
    执行切换adb用户操作：
    开启剪切板权限 = 在容器内 /vendor/build.prop 写入 ro.adb.ar=0（需重启生效）
    先删除已有 ro.adb.ar= 行，再在 "# end of file" 前插入，末尾用 grep -c 回读校验，
    避免镜像里没有该行时 sed 只替换不插入导致的「假成功」。
    :param container_ip: 容器IP地址
    :return: (执行成功标识, 执行状态, 响应信息)
    """
    try:
        # 1. 先执行 adb connect <containerIp>
        connect_cmd = f"adb connect {container_ip}"
        logger.info(f"正在执行adb连接：{connect_cmd}")
        connect_result = os.popen(connect_cmd).read()
        # 检查连接结果，允许已连接状态
        if "failed" in connect_result.lower() and "already connected" not in connect_result.lower():
            error_msg = f"adb连接失败：{connect_result.strip()}"
            logger.error(error_msg)
            return False, "失败", error_msg

        # 第一步：执行adb shell进入shell进程
        adb_cmd = f"adb -s {container_ip} shell"
        logger.info(f"正在执行adb shell进入容器：{adb_cmd}")

        # 第二步：在shell进程中执行命令（先删后插，末尾 grep -c 输出命中行数用于校验）
        shell_commands = (
            "mount -o remount,rw /vendor && "
            "sed -i '/^ro\\.adb\\.ar=/d' /vendor/build.prop && "
            "if grep -q '# end of file' /vendor/build.prop; then "
            "sed -i '/# end of file/i ro.adb.ar=0' /vendor/build.prop; "
            "else echo 'ro.adb.ar=0' >> /vendor/build.prop; fi && "
            "mount -o remount,ro /vendor && "
            "grep -c '^ro\\.adb\\.ar=0$' /vendor/build.prop"
        )
        logger.info(f"在shell中执行命令：{shell_commands}")

        # 使用subprocess交互模式执行
        process = subprocess.Popen(adb_cmd, shell=True, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
        stdout, stderr = process.communicate(input=shell_commands + "\n")
        exit_code = process.returncode
        result = stdout + stderr

        # 检查命令执行结果
        if exit_code != 0 or "Permission denied" in result or "No such file or directory" in result:
            error_msg = f"命令执行失败，退出码：{exit_code}，结果：{result.strip()}"
            logger.error(error_msg)
            return False, "失败", error_msg

        # 校验写入结果：grep -c 最后一行必须为 1，否则视为未真正写入
        count = (stdout.strip().splitlines() or [""])[-1].strip()
        if count != "1":
            error_msg = f"写入后校验失败，ro.adb.ar=0 命中行数为[{count}]，结果：{result.strip()}"
            logger.error(error_msg)
            return False, "失败", error_msg

        success_msg = f"切换adb用户成功：{container_ip}"
        logger.info(success_msg)
        return True, "成功", success_msg

    except Exception as e:
        error_msg = f"切换adb用户失败：{str(e)}"
        logger.error(error_msg, exc_info=True)
        return False, "失败", error_msg

def main():
    """
    主函数，处理命令行参数并执行操作
    """
    # 尝试导入argparse，若缺失则安装（标准库通常不会缺失，此处为保险起见）
    try:
        import argparse
    except ImportError:
        logger.error("argparse模块缺失，标准库异常，请检查Python安装")
        return

    # 安装依赖（预留扩展）
    if not install_dependencies():
        logger.error("依赖安装失败，退出执行")
        sys.exit(1)

    parser = argparse.ArgumentParser(description='执行切换adb用户操作')
    parser.add_argument('--container_ip', type=str, required=True, help='容器IP地址')

    args = parser.parse_args()
    container_ip = args.container_ip

    logger.info(f"开始执行切换adb用户操作，容器IP: {container_ip}")

    success, status, message = switch_adb_user_operation(container_ip)
    print(f"执行结果: {status}")
    print(f"详细信息: {message}")

    if success:
        sys.exit(0)
    else:
        sys.exit(1)

if __name__ == "__main__":
    main()