package cn.callfans.mobile.server.impl.forest.client;


import cn.callfans.mobile.server.impl.forest.cmdexec.ExecResult;
import cn.callfans.mobile.server.impl.forest.cmdexec.local.ExecLocal;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 应用管理
 *
 * @author lay
 */
@Slf4j
public class AppClient {

    /**
     * 安装应用
     * <pre>
     *     -g 授权应用列表中的所有权限，
     *     -r 如果已经安装了，就覆盖安装，不删除原数据
     *     -i 指定安装应用名称
     *     -d 允许降级安装
     * </pre>
     */
    private static final String COMMAND_APP_INSTALL = " -s {ip:port} install -g -r -d ~/data/{apkPath}; rm -f ~/data/{apkPath}";

    /**
     * 从minio或http下载安装包
     */
    private static final String DOWNLOAD_APK = "sh /opt/download_file.sh %s %s %s";

    /**
     * 指定安装包名称
     */
    @Deprecated
    private static final String COMMAND_APP_INSTALL_PACKAGE_NAME = " -s {ip:port} install -g -r {apkName} {apkPath}";

    /**
     * 卸载应用
     */
    private static final String COMMAND_APP_UNINSTALL = " -s {ip:port} shell pm uninstall {apkName}";

    /**
     * 断开 ADB 传输
     */
    private static final String COMMAND_DEVICE_DISCONNECT = " disconnect {ip:port}";

    /**
     * 解压xapk应用
     */
    private static final String COMMAND_XAPK_UNZIP = " -s {ip:port} shell unzip ~/data/{xapkName} -d ~/data/{extractDir}";

    /**
     * 禁用包验证器 1 adb -s 172.25.14.80 shell settings put global verifier_verify_adb_installs 0
     */
    private static final String COMMAND_DISABLE_VERIFIER = " -s {ip:port} shell settings put global verifier_verify_adb_installs 0";

    /**
     * 禁用包验证器 2 adb -s 172.25.15.80 shell settings put global package_verifier_enable 0
     */
    private static final String COMMAND_DISABLE_VERIFIER_2 = " -s {ip:port} shell settings put global package_verifier_enable 0";

    /**
     * 安装主应用 adb -s 172.25.14.80 install youtube_extracted/com.google.android.youtube.apk
     */
    private static final String COMMAND_INSTALL_MAIN_APP = " -s {ip:port} install -g -r ~/data/{extractDir}/{apkName}";

    /**
     * 安装所有拆分的apk adb -s 172.25.14.80 install-multiple youtube_extracted/*.apk
     */
    private static final String COMMAND_INSTALL_ALL_APK = " -s {ip:port} install-multiple ~/data/{extractDir}/*.apk";



    /**
     * 已安装应用列表
     * <pre>
     *     -e 进行过滤以仅显示已启用的软件包。
     *     -3 进行过滤以仅显示第三方软件包。
     *     filter是用来过滤指定的 app 的，不传就是查全部
     * </pre>
     */
    private static final String COMMAND_APP_LIST = " -s {ip:port} shell pm list  packages -e -3 {filter}";


    /**
     * 安装XAPK包
     *
     * @param deviceIp 设备IP
     * @param port 设备端口
     * @param apkPath APK路径
     * @param appFullName 应用完整名称
     * @return 执行结果
     * @throws IOException IO异常
     * @throws IllegalAccessException 非法访问异常
     */
//    public ExecResult installXapkPackage(String deviceIp, String port, String apkPath, String appFullName)
//            throws IOException, IllegalAccessException {
//        ExecLocal execLocal = new ExecLocal();
//
//        // 1. 连接设备
//        String host = deviceIp + ":" + port;
//        String cmdDeviceConnect = EnvProperty.compile(DeviceClient.COMMAND_DEVICE_CONNECT, host);
//        execLocal.execCommand(cmdDeviceConnect);
//        log.info("连接设备: {}", host);
//
//        // 2. 下载XAPK文件
//        ExecResult downloadResult = execLocal.execCommand(String.format(DOWNLOAD_APK, apkPath, host, appFullName));
//        if (!downloadResult.getStates()) {
//            throw new IllegalAccessException("下载XAPK文件失败: " + downloadResult.getResult());
//        }
//        log.info("下载XAPK文件成功: {}", apkPath);
//
//        // 3. 解压XAPK文件 - 修正参数传递
//        String extractDir = appFullName.substring(0, appFullName.lastIndexOf(".")).toLowerCase();
//        // 传递 appFullName 作为 xapkName 参数
//        String cmdUnzip = EnvProperty.compile(AppClient.COMMAND_XAPK_UNZIP, host, appFullName, extractDir);
//        ExecResult unzipResult = execLocal.execCommand(cmdUnzip);
//
//        if (!unzipResult.getStates()) {
//            throw new IllegalAccessException("解压XAPK文件失败: " + unzipResult.getResult());
//        }
//        log.info("解压XAPK文件成功: {}", extractDir);
//
//        // 4. 禁用包验证器
//        String cmdDisableVerifier = EnvProperty.compile(AppClient.COMMAND_DISABLE_VERIFIER, host);
//        execLocal.execCommand(cmdDisableVerifier);
//        log.info("禁用包验证器成功1: {}", cmdDisableVerifier);
//
//        String cmdDisableVerifier2 = EnvProperty.compile(AppClient.COMMAND_DISABLE_VERIFIER_2, host);
//        execLocal.execCommand(cmdDisableVerifier2);
//        log.info("禁用包验证器成功2: {}", cmdDisableVerifier2);
//
//        // 5. 使用 install-multiple 命令安装所有APK文件
//        String cmdInstallAllApk = EnvProperty.compile(AppClient.COMMAND_INSTALL_ALL_APK, host, extractDir);
//        ExecResult installResult = execLocal.execCommand(cmdInstallAllApk);
//        log.info("安装所有APK文件成功: {}", cmdInstallAllApk);
//
//        if (!installResult.getStates()) {
//            throw new IllegalAccessException("安装APK文件失败: " + installResult.getResult());
//        }
//
//        return installResult;
//    }



    /**
     * 安装应用
     *
     * @param ip      设备的 ip
     * @param port    设备的端口
     * @param apkPath 安装包路径
     * @return
     * @throws IOException
     */
    public ExecResult installPackage(String ip, String url, String apkName) throws IOException, IllegalAccessException {
        ExecLocal execLocal = new ExecLocal();
        String host = ip + ":" + "5555";
        String cmdDeviceConnect = EnvProperty.compile(DeviceClient.COMMAND_DEVICE_CONNECT, host);
        execLocal.execCommand(cmdDeviceConnect);
        return execLocal.execCommand(String.format(DOWNLOAD_APK, url, host, apkName));
//        String cmdDeviceWm = EnvProperty.compile(COMMAND_APP_INSTALL, host, apkName); // 拼接minio链接下载，安装后删除
//        log.info("即将执行的命令：{}" , cmdDeviceWm);
//        ExecResult execResult = execLocal.execCommand(cmdDeviceWm);

//        if (execResult.getStates()) {
//            return execResult;
//        } else {
//            log.error("[{}]安装失败: {}", host.concat(apkName) , execResult.getResult());
//            throw new BusinessException(execResult.getResult());
//        }
    }

    /**
     * 安装应用
     *
     * @param ip      设备的 ip
     * @param port    设备的端口
     * @param apkPath 安装包路径
     * @param apkName 指定应用名称
     * @return
     * @throws IOException
     */
    @Deprecated
    public ExecResult installPackage(String ip, String port, String apkPath, String apkName) throws IOException, IllegalAccessException {
        ExecLocal execLocal = new ExecLocal();
        String jarPath = System.getProperty("user.dir");

        String host = ip + ":" + port;

        String cmdDeviceConnect = EnvProperty.compile(DeviceClient.COMMAND_DEVICE_CONNECT, host);
        execLocal.execCommand(cmdDeviceConnect);

        String cmdDeviceWm = EnvProperty.compile(COMMAND_APP_INSTALL_PACKAGE_NAME, host, apkPath);

        // 应用名不为空，使用-i 指令设置应用名
        if (StrUtil.isBlank(apkName)) {
            cmdDeviceWm = cmdDeviceWm.replace("{apkName}", "-i" + apkName);
        } else {
            cmdDeviceWm = cmdDeviceWm.replace("{apkName}", "");
        }
        ExecResult execResult = execLocal.execCommand(cmdDeviceWm);
        if (execResult.getStates()) {
            return execResult;
        } else {
            log.error("[{}]安装失败: {}", apkPath, execResult.getResult());
            throw new IllegalAccessException(execResult.getResult());
        }
    }

    /**
     * 卸载应用
     *
     * @param ip      设备的 ip
     * @param port    设备的端口
     * @param apkName 应用名称，使用{@linkplain #appList}获取应用名称
     * @return
     * @throws IOException
     * @throws IllegalAccessException
     */
    public ExecResult uninstallPackage(String ip, String port, String apkName) throws IOException, IllegalAccessException {
        ExecLocal execLocal = new ExecLocal();
        String jarPath = System.getProperty("user.dir");
        String host = ip + ":" + port;

        String cmdDeviceConnect = EnvProperty.compile(DeviceClient.COMMAND_DEVICE_CONNECT, host);
        execLocal.execCommand(cmdDeviceConnect);

        String cmdDeviceWm = EnvProperty.compile(COMMAND_APP_UNINSTALL, host, apkName);
        ExecResult execResult = execLocal.execCommand(cmdDeviceWm);

        if (execResult.getStates()) {
            return execResult;
        } else {
            log.error("[{}]卸载失败: {}", apkName, execResult.getResult());
            throw new IllegalAccessException(execResult.getResult());
        }
    }

    /**
     * 查询已安装应用列表
     *
     * @param ip     设备的 ip
     * @param port   设备的端口
     * @param filter 要过滤查询的 app 包名关键字，不传就查所有
     * @return 应用包名列表（去重、去空白）
     */
    public List<String> appList(String ip, String port, String filter) throws IOException, IllegalAccessException {
        ExecLocal execLocal = new ExecLocal();
        String host = ip + ":" + port;

        String cmdDeviceConnect = EnvProperty.compile(DeviceClient.COMMAND_DEVICE_CONNECT, host);
        execLocal.execCommand(cmdDeviceConnect);

        String cmdDeviceWm = EnvProperty.compile(COMMAND_APP_LIST, host);

        if (StrUtil.isBlank(filter)) {
            cmdDeviceWm = cmdDeviceWm.replace("{filter}", "");
        } else {
            cmdDeviceWm = cmdDeviceWm.replace("{filter}", filter);
        }

        ExecResult execResult = execLocal.execCommand(cmdDeviceWm);
        if (!execResult.getStates()) {
            log.error("[{}]查询已安装应用列表失败: {}", filter, execResult.getResult());
            throw new IllegalAccessException(execResult.getResult());
        }

        // ExecLocal 不填充 lineResult，统一从 result 文本解析
        String rawResult = execResult.getResult();
        if (StrUtil.isBlank(rawResult)) {
            return java.util.Collections.emptyList();
        }
        // adb 输出每行格式："package:com.example.app"，兼容异常行/空行/重复包名
        return java.util.Arrays.stream(rawResult.split("\\r?\\n"))
                .map(String::trim)
                .filter(line -> line.startsWith("package:"))
                .map(line -> line.substring("package:".length()).trim())
                .filter(StrUtil::isNotBlank)
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * 断开与设备的 ADB 传输。
     * <p>
     * 云机里的 adbd 只接受一条 TCP 传输：查询完不 disconnect，这条传输会一直挂在
     * 本机的 adb 服务里，RPA 等别的 adb 客户端再连同一台云机就只能是 {@code offline}。
     *
     * @param ip   设备 ip
     * @param port 设备端口
     */
    public void disconnect(String ip, String port) {
        String host = ip + ":" + port;
        try {
            String command = EnvProperty.compile(COMMAND_DEVICE_DISCONNECT, host);
            new ExecLocal().execCommand(command);
        } catch (Exception e) {
            log.warn("断开 ADB 传输 {} 失败: {}", host, e.getMessage());
        }
    }

}
