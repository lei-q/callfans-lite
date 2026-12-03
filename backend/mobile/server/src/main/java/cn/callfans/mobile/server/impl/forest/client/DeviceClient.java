package cn.callfans.mobile.server.impl.forest.client;

import cn.callfans.commons.annotation.Mapping;
import cn.callfans.commons.enums.AdbDeviceEnum;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.enums.AiboxDeviceAdbEnum;
import cn.callfans.mobile.api.enums.DeviceModeEnum;
import cn.callfans.mobile.server.impl.forest.client.constant.AndroidDockerCommandConstant;
import cn.callfans.mobile.server.impl.forest.client.vo.DeviceDockerNetworkVo;
import cn.callfans.mobile.server.impl.forest.client.vo.DeviceVo;
import cn.callfans.mobile.server.impl.forest.cmdexec.ExecResult;
import cn.callfans.mobile.server.impl.forest.cmdexec.local.ExecLocal;
import cn.callfans.mobile.server.impl.forest.cmdexec.remote.ExecRemote;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONNull;
import cn.hutool.json.JSONUtil;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.io.ClassPathResource;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;

/**
 * 设备管理客户端
 *
 * @author lay
 */
@Slf4j
public class DeviceClient {

    private EnvProperty env = new EnvProperty();

//    private String proxyIp;

//    @Value("${proxy_port}")
//    private String proxyPort = "1080";

    /**
     * 设备计数命令
     */
    private static final String COMMAND_DEVICE_COUNT_NUM = "docker ps -a |grep con -c";
    /**
     * 设备信息
     */
    private static final String COMMAND_DEVICE_INFO = "docker ps -a -f name=con" /*"docker ps -a |grep android"*/;

    private static final String COMMAND_PULL_IMAGES = "docker pull {imageName}:{imageTag}";

    /**
     * 设备分辨率
     */
    public static final String COMMAND_DEVICE_WM = " -s {ip:port} shell wm size";
    /**
     * 设备分辨率 - 先连接再执行 shell
     */
    public static final String COMMAND_DEVICE_CONNECT = " connect {ip:port}";

    /**
     * 设备绑定端口
     */
    private static final String COMMAND_DEVICE_PORT = "docker inspect --format='{{range $p, $conf := .NetworkSettings.Ports}} {{(index $conf 0).HostPort}} {{end}}' %s";

    /**
     * 导出设备UI 树
     */
    private static final String COMMAND_DEVICE_UI_TREE_DUMP = " -s {ip:port} shell uiautomator dump /sdcard/ui_tree.xml";
    /**
     * 拉取设备UI 树
     */
    private static final String COMMAND_DEVICE_UI_TREE_PULL = " -s {ip:port} pull /sdcard/ui_tree.xml {localPath}";

    /**
     * 导出屏幕截屏
     */
    private static final String COMMAND_DEVICE_SCREENCAP_DUMP = " -s {ip:port} shell screencap /sdcard/screen.png";

    /**
     * 拉取屏幕截屏
     */
    private static final String COMMAND_DEVICE_SCREENCAP_PULL = " -s {ip:port} pull /sdcard/screen.png {localPath}";
    /**
     * 设置设备网络代理
     */
    private static final String COMMAND_DEVICE_PROXY = " -s {ip:port} shell settings put global http_proxy {proxy_ip:proxy_port}";

    /**
     * 移除设备网络代理 1
     */
    private static final String COMMAND_DEVICE_PROXY_DELETED = " -s {ip:port} shell settings delete global http_proxy";
    /**
     * 移除设备网络代理 2
     */
    private static final String COMMAND_DEVICE_PROXY_DELETED_AND_2 = " -s {ip:port} shell settings delete global global_http_proxy_host";

    /**
     * 设置参数
     */
    private static final String COMMAND_DEVICE_SETPROP = " -s {ip:port} shell setprop {key} {value}";


    /**
     * ui 树保存的根路径
     */
    private static final String UI_TREE_FILE_PATH = "/home/swift/data/ui-tree/";

    private static final String COMMAND_DEVICE_PORT_MAPPING = " /opt/arm/venv/bin/python /opt/arm/websocket_start.py %s:%s %s:5555 &";

    private static final String UNZIP_ZIP = "unzip -o -d / %s";

    /**
     * 查看当前进程号
     */
    private static final String COMMAND_DEVICE_CHECK_PORT = "pgrep -f %s";

    private static final String RESET_DOCKER_IMAGE = "sh /home/inkfish/docker_sh/run_android.sh %s %s %s";

    private static final String COMMAND_DEVICE_INFO_ONE = "docker ps -a -f name=android_%s";

    /**
     * 新增或重置 3588 设备
     */
    private static final String ADD_RST_DOCKER_IMAGE_3588 = "/opt/as80/bin/reloadcon %s %s";
    /**
     * 查询 3588 新增设备信息
     */
    private static final String COMMAND_DEVICE_INFO_ONE_3588 = "docker ps -a -f name=%s";

//    public DeviceClient() {
//        this.proxyIp = SpringUtil.getProperty("mobile.proxy_ip");
//    }

//    /**
//     * 修改设备IMEI
//     */
//    private static final String COMMAND_MODIFY_IMEI = "sudo sed -i 's/%IMEI_OLD%/%IMEI_NEW%/g' /etc/.build.con_1";

    /**
     * 重置设备镜像
     *
     * @param ip
     * @param serNum
     * @param imageName
     * @return
     */
    public List<DeviceVo> resetDeviceImages(String ip, String serNum, String imageName) throws JSchException, IOException, IllegalAccessException {
        List<DeviceVo> result = new ArrayList<>();
        ExecRemote execRemote = new ExecRemote(ip, env.getNodeUser(), env.getNodePsw(), false);
        ExecResult exec = execRemote.exec(String.format(RESET_DOCKER_IMAGE, imageName, serNum, "other"));
        log.info("重置镜像脚本执行结果，result:[{}]", JSON.toJSONString(exec));
        ExecRemote execRemoteSelectOne = new ExecRemote(ip, env.getNodeUser(), env.getNodePsw(), false);
        ExecResult execRemoteSelectOneResult = execRemoteSelectOne.exec(String.format(COMMAND_DEVICE_INFO_ONE, serNum));
        log.info("获取重置后镜像操作结果，result：【{}】", JSON.toJSONString(execRemoteSelectOneResult));
        if (execRemoteSelectOneResult.getStates()) {
            List<String> lineResult = execRemoteSelectOneResult.getLineResult();
            String head = lineResult.get(0);
            for (int i = 1; i < lineResult.size(); i++) {
                // 转换行数据
                DeviceVo deviceVo = lineDataConvert(head, lineResult.get(i));
                String wm = wmByContainerId(ip, deviceVo.getContainerId());
                deviceVo.setIp(ip);
                deviceVo.setWm(wm);
                result.add(deviceVo);
            }
        } else
            log.warn("「{}」>[{}]命令执行失败: {}", ip, COMMAND_DEVICE_INFO_ONE, execRemoteSelectOneResult.getResult());
        return result;
    }

    /**
     * 新版 3588 重置设备镜像
     *
     * @param nodeIp
     * @param serNum
     * @param imageName
     * @param conName
     * @return
     * @throws JSchException
     * @throws IOException
     * @throws IllegalAccessException
     */
    public DeviceVo resetDevice_3588(String nodeIp, String serNum, String imageName, String conName) throws JSchException, IOException, IllegalAccessException {
        ExecRemote execRemote = new ExecRemote(nodeIp, env.getNodeUser(), env.getNodePsw(), false);
        ExecResult exec = execRemote.exec(String.format(ADD_RST_DOCKER_IMAGE_3588, serNum, imageName));
        log.info("重置镜像脚本执行结果，result:[{}]", JSON.toJSONString(exec));
        ExecRemote execRemoteSelectOne = new ExecRemote(nodeIp, env.getNodeUser(), env.getNodePsw(), false);
        ExecResult execRemoteSelectOneResult = execRemoteSelectOne.exec(String.format(COMMAND_DEVICE_INFO_ONE_3588, conName));
        log.info("获取重置后镜像操作结果，result：【{}】", JSON.toJSONString(execRemoteSelectOneResult));
        DeviceVo deviceVo = null;
        if (execRemoteSelectOneResult.getStates()) {
            List<String> lineResult = execRemoteSelectOneResult.getLineResult();
            String head = lineResult.get(0);
            for (int i = 1; i < lineResult.size(); i++) {
                // 转换行数据
                deviceVo = lineDataConvert(head, lineResult.get(i));
                if (StringUtils.isNoneBlank(deviceVo.getContainerId())) {
                    DeviceDockerNetworkVo deviceNetFromDocker = this.getDeviceNetFromDocker(nodeIp, deviceVo.getContainerId());
                    if (Objects.nonNull(deviceNetFromDocker)) {
                        deviceVo.setDeviceIp(deviceNetFromDocker.getIPAddress());
                        deviceVo.setDeviceMac(deviceNetFromDocker.getMacAddress());
                    }
                }
                deviceVo.setConIdx(Integer.valueOf(deviceVo.getNames().substring(deviceVo.getNames().length() - 1)));
                deviceVo.setIp(nodeIp);
                deviceVo.setWm("1080x1920");
            }
        } else
            log.warn("「{}」>[{}]命令执行失败: {}", nodeIp, COMMAND_DEVICE_INFO_ONE_3588, execRemoteSelectOneResult.getResult());
        return deviceVo;
    }

    /**
     * 检查端口映射并对镜像进行重启
     *
     * @param ip          目标服务器
     * @param targetPort  目标端口 1556X
     * @param deviceIp 设备地址
     * @return 处理结果
     * @throws JSchException
     * @throws IOException
     */
    public static Boolean portMapping(String userName, String password, String ip, String targetPort, String deviceIp, ArmChipEnum chip, Boolean isRestart) throws JSchException,
            IOException, SftpException {
        ExecRemote execMappingRemote = new ExecRemote(ip, userName, password, false);
        NodeClient.pushFile(execMappingRemote, "device_port_mapping.sh");
        NodeClient.pushFile(execMappingRemote, "websocket_start.py");
        log.info("推送投屏启动脚本成功");
        ExecResult exec = execMappingRemote.exec("bash /home/" + execMappingRemote.getUser() + "/device_port_mapping.sh "
                .concat(ip.concat(" ".concat(deviceIp.concat(" ".concat(targetPort).concat(" ".concat(chip.name().concat(" ").concat(String.valueOf(isRestart)))))))));
//        ExecResult exec = execMappingRemote.exec(String.format(COMMAND_DEVICE_PORT_MAPPING, ip, targetPort, deviceIp));
        log.info("端口处理结果：[{}]", JSON.toJSONString(exec));
        return exec.getStates();
    }

    /**
     * 获取设备分辨率 by ip and ports
     *
     * @param ip    设备 ip
     * @param ports 设备端口列表（可变参数）
     * @return
     * @throws IOException
     */
    public Map<String, String> wmByIpAndPorts(String ip, String... ports) throws IOException {
        Map<String, String> wmMap = new HashMap<>(ports.length);
        ExecLocal execLocal = new ExecLocal();

        String cmdDeviceConnent = EnvProperty.compile(COMMAND_DEVICE_CONNECT);
        String cmdDeviceWm = EnvProperty.compile(COMMAND_DEVICE_WM);
        for (String port : ports) {
            String host = ip + ":" + port;

            cmdDeviceConnent = EnvProperty.multiParam(cmdDeviceConnent, host);
            execLocal.execCommand(cmdDeviceConnent);

            cmdDeviceWm = EnvProperty.multiParam(cmdDeviceWm, host);
            ExecResult execResult = execLocal.execCommand(cmdDeviceWm);

            if (execResult.getStates()) {
                String[] split = StringUtils.split(execResult.getResult(), ":");
                split[1].trim();
                wmMap.put(port, split[1].trim());
            } else {
                wmMap.put(port, execResult.getResult());
            }
        }

        return wmMap;
    }

    /**
     * 获取设备分辨率
     *
     * @param ports 设备端口列表（可变参数）
     * @return
     * @throws IOException
     */
    public Map<String, String> wm(String ip, String... ports) throws IOException {
//        ExecRemote execRemote = new ExecRemote(ip, env.getNodeUser(), env.getNodePsw(), false);
        return wmByIpAndPorts(ip, ports);
    }


    /**
     * 根据设备ip信息获取设备内部配置信息
     *
     * @param deviceIp 设备独立ip
     * @return 设备配置信息
     */
    public static Map<String, String> getDeviceConfigInfo(String deviceIp, ArmChipEnum chipEnum) throws IOException {
        Map<String, String> configInfoMap = new HashMap<>();
        // 没有本地地址的设备（云端设备 / 盒子没上报 IP）连不上本机 adb，
        // 再往下拼命令只会得到 "null:5555" 这种废命令，直接跳过
        if (StrUtil.isBlank(deviceIp)) {
            log.warn("设备没有本地IP，跳过读取设备配置信息，chip={}", chipEnum);
            return configInfoMap;
        }
        if (chipEnum == null) {
            log.warn("设备芯片类型为空，跳过读取设备配置信息，deviceIp={}", deviceIp);
            return configInfoMap;
        }
        String s = deviceIp + ":5555";
        ExecLocal execLocal = new ExecLocal();
        String commandDeviceConnect = EnvProperty.compile(COMMAND_DEVICE_CONNECT, s);
        execLocal.execCommand(commandDeviceConnect);
        switch (chipEnum) {
            case AIBOX_L02 -> {
                String commandAdb = EnvProperty.compile(" -s {ip:port} shell dg dump prop", s);
                ExecResult execResult = execLocal.execCommand(commandAdb);
                if (execResult.getStates() && StrUtil.isNotBlank(execResult.getResult())) {
                    String adbExecResult = execResult.getResult();
                    adbExecResult = adbExecResult.replace("Success", "").replaceAll("[\\r\\n]", "");
                    Map<String, Object> prop = JSONUtil.parseObj(adbExecResult).get("prop", Map.class);
                    for (Map.Entry<String, Object> entry : prop.entrySet()) {
                        if (entry.getValue() instanceof JSONNull) {
                            configInfoMap.put(entry.getKey(), null);
                        } else {
                            configInfoMap.put(entry.getKey(), entry.getValue().toString());
                        }
                    }
                }
                String commandAdbSim = EnvProperty.compile(" -s {ip:port} shell dg dump sim", s);
                ExecResult execResultSim  = execLocal.execCommand(commandAdbSim);
                if (execResultSim.getStates() && StrUtil.isNotBlank(execResultSim.getResult())) {
                    String adbExecResult = execResultSim.getResult();
                    adbExecResult = adbExecResult.replace("Success", "").replaceAll("[\\r\\n]", "");
                    Map<String, Object> sim = JSONUtil.parseObj(adbExecResult).get("sim", Map.class);
                    for (Map.Entry<String, Object> entry : sim.entrySet()) {
                        if (entry.getValue() instanceof JSONNull) {
                            configInfoMap.put(entry.getKey(), null);
                        } else {
                            configInfoMap.put(entry.getKey(), entry.getValue().toString());
                        }
                    };
                }
            }
            case ARM_3588, ARM_3399, REAL_MOBILE -> {
                for (AdbDeviceEnum value : AdbDeviceEnum.values()) {
                    String commandAdb = EnvProperty.compile(value.getCommand(), s);
                    ExecResult execResult = execLocal.execCommand(commandAdb);
                    if (execResult.getStates()) {
                        String trim = execResult.getResult().replaceAll("\n", "");
                        if (StringUtils.isNoneBlank(trim)) {
                            configInfoMap.put(value.getAdbKey(), trim);
                        } else {
                            log.info("{}空值，赋值默认值", value.getAdbKey());
                            configInfoMap.put(value.getAdbKey(), DeviceModeEnum.OTHER.name());
                        }
                    }
                }
            }
            default -> {
                log.error("暂时支持的设备类型");
            }
        }

        return configInfoMap;
    }

    /**
     * 查询设备系统版本时单条 adb 命令的默认上限（毫秒）
     */
    private static final long DEVICE_VERSION_TIMEOUT_MILLIS = 15000L;

    /**
     * 根据设备ip信息获取设备内部配置信息
     *
     * @param deviceIp 设备独立ip
     * @return 设备配置信息
     */
    public static String getAiboxDeviceVersionConfigInfo(String deviceIp) {
        return getAiboxDeviceVersionConfigInfo(deviceIp, DEVICE_VERSION_TIMEOUT_MILLIS);
    }

    /**
     * 根据设备ip信息获取设备内部配置信息（带超时）。
     * <p>设备离线时 connect 与 getprop 都会长时间挂起，调用方应显式传入上限。</p>
     *
     * @param deviceIp      设备独立ip
     * @param timeoutMillis 单条 adb 命令的超时（毫秒），小于等于 0 表示不限制
     * @return 系统版本，查询失败返回 null
     */
    public static String getAiboxDeviceVersionConfigInfo(String deviceIp, long timeoutMillis) {
        // 没有本地地址的设备连不上本机 adb，跳过而不是拼出 "null:5555" 这种废命令
        if (StrUtil.isBlank(deviceIp)) {
            log.warn("设备没有本地IP，跳过读取系统版本");
            return null;
        }
        String s = deviceIp + ":5555";
        Map<AiboxDeviceAdbEnum, String> configInfoMap = new HashMap<>();
        ExecLocal execLocal = new ExecLocal();
        String commandDeviceConnect = EnvProperty.compile(COMMAND_DEVICE_CONNECT, s);
        try {
            execLocal.execCommand(commandDeviceConnect, timeoutMillis);
            String commandAdb = EnvProperty.compile(AdbDeviceEnum.COMMAND_DEVICE_VERSION.getCommand(), s);
            ExecResult execResult = execLocal.execCommand(commandAdb, timeoutMillis);
            if (execResult.getStates()) {
                return execResult.getResult().replaceAll("\n", "");
            }
        } catch (IOException e) {
            log.error("执行失败：[{}]", e.getMessage());
        }
        log.info("获取后adb信息：{}", JSON.toJSONString(configInfoMap));
        return null;
    }

    /**
     * 获取设备分辨率 by 容器 id
     *
     * @param containerId 容器 id
     * @return
     * @throws IOException
     */
    public String wmByContainerId(String ip, String containerId) throws IOException, JSchException {

        ExecRemote execRemote = new ExecRemote(ip, env.getNodeUser(), env.getNodePsw(), false);

        ExecResult exec = execRemote.exec(String.format(COMMAND_DEVICE_PORT, containerId));

        if (!exec.getStates()) {
            return "";
        }

        String port = exec.getResult().trim();

        ExecLocal execLocal = new ExecLocal();

        String host = execRemote.getHost() + ":" + port;

        String commandDeviceConnect = EnvProperty.compile(COMMAND_DEVICE_CONNECT, host);
        execLocal.execCommand(commandDeviceConnect);

        String cmdDeviceWm = EnvProperty.compile(COMMAND_DEVICE_WM, host);
        ExecResult execResult = execLocal.execCommand(cmdDeviceWm);

        if (execResult.getStates()) {
            String[] split = StringUtils.split(execResult.getResult(), ":");
            return split[1].trim();
        }
        return "";
    }


    /**
     * 获取设备信息
     *
     * @param ip           节点ip
     * @param container_id 容器id
     * @return
     * @throws IOException
     * @throws JSchException
     */
    public DeviceDockerNetworkVo getDeviceNetFromDocker(String ip, String container_id) throws IOException, JSchException {

        ExecRemote execRemote = new ExecRemote(ip, env.getNodeUser(), env.getNodePsw(), false);

        String device_network = String.format(AndroidDockerCommandConstant.COMMAND_DEVICE_NETWORK_INFO_3588, container_id);
        log.info("开始获取 [{}] 下设备 [{}] 网络信息: [{}]", ip, container_id, device_network);
        ExecResult exec = execRemote.exec(device_network);
        if (exec.getStates()) {
            String result = exec.getResult();
            DeviceDockerNetworkVo parse = JSONObject.parseObject(result, DeviceDockerNetworkVo.class);
            log.info("获取 [{}] 下设备 [{}] 网络信息: [{}]", ip, container_id, JSON.toJSONString(parse));
            return parse;
        }
        return null;
    }

    /**
     * 获取设备信息
     *
     * @param ip           节点ip
     * @param container_id 容器id
     * @return
     * @throws IOException
     * @throws JSchException
     */
    public DeviceDockerNetworkVo getDeviceNetFromDocker(ExecRemote execRemote, String container_id, String ip) throws IOException, JSchException {

//        ExecRemote execRemote = new ExecRemote(ip, username, password, false);

        String device_network = String.format(AndroidDockerCommandConstant.COMMAND_DEVICE_NETWORK_INFO_3399, container_id);
        log.info("开始获取 [{}] 下设备 [{}] 网络信息: [{}]", ip, container_id, device_network);
        ExecResult exec = execRemote.exec_new(device_network);
        if (exec.getStates()) {
            String result = exec.getResult();
            DeviceDockerNetworkVo parse = JSONObject.parseObject(result, DeviceDockerNetworkVo.class);
            log.info("获取 [{}] 下设备 [{}] 网络信息: [{}]", ip, container_id, JSON.toJSONString(parse));
            return parse;
        }
        return null;
    }

    /**
     * 设备计数
     *
     * @param ips
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public Map<String, Integer> countNum(List<String> ips) throws JSchException, IOException {

        Map<String, Integer> result = new HashMap<>(ips.size());

        for (String ip : ips) {
            ExecRemote execRemote = new ExecRemote(ip, env.getNodeUser(), env.getNodePsw(), false);

            ExecResult exec = execRemote.exec(COMMAND_DEVICE_COUNT_NUM);

            if (exec.getStates()) {
                result.put(ip, Integer.valueOf(exec.getResult()));
            } else {
                result.put(ip, 0);
                log.warn("「{}」>[{}]命令执行失败: {}", ip, COMMAND_DEVICE_COUNT_NUM, exec.getResult());
            }


        }
        return result;

    }


    /**
     * 设备计数
     *
     * @param ip
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public Integer countNum(String ip, String userName, String passwd) throws JSchException, IOException {
        ExecRemote execRemote = new ExecRemote(ip, userName, passwd, false);
        ExecResult exec = execRemote.exec(COMMAND_DEVICE_COUNT_NUM);
        if (exec.getStates()) {
            return Integer.valueOf(exec.getResult());
        } else {
            log.warn("「{}」>[{}]命令执行失败: {}", ip, COMMAND_DEVICE_COUNT_NUM, exec.getResult());
            return 0;
        }
    }

    /**
     * 设备信息
     *
     * @return List设备列表
     * @throws JSchException ssh 远程指令异常
     * @throws IOException   IO 异常
     */
    public List<DeviceVo> devices_3588(ExecRemote execRemote, String ip) throws JSchException, IOException, IllegalAccessException {

        List<DeviceVo> result = new ArrayList<>();
        ExecResult exec = execRemote.exec_new(COMMAND_DEVICE_INFO);
        if (exec.getStates()) {
            List<String> lineResult = exec.getLineResult();
            String head = lineResult.get(0);
            for (int i = 1; i < lineResult.size(); i++) {
                // 转换行数据
                DeviceVo deviceVo = lineDataConvert(head, lineResult.get(i));
                if (null != deviceVo.getContainerId()) {
                    DeviceDockerNetworkVo deviceNetFromDocker = this.getDeviceNetFromDocker(ip, deviceVo.getContainerId());
                    if (Objects.nonNull(deviceNetFromDocker)) {
                        deviceVo.setDeviceIp(deviceNetFromDocker.getIPAddress());
                        deviceVo.setDeviceMac(deviceNetFromDocker.getMacAddress());
                    }
                }
                deviceVo.setConIdx(Integer.valueOf(deviceVo.getNames().substring(deviceVo.getNames().length() - 1)));
//                    String wm = wmByContainerId(ip, deviceVo.getContainerId());
                deviceVo.setIp(ip);
                deviceVo.setWm("1080x1920");
                result.add(deviceVo);
            }
        }
        return result;

    }

    /**
     * 设备信息
     *
     * @param ip ip
     * @return List设备列表
     * @throws JSchException ssh 远程指令异常
     * @throws IOException   IO 异常
     */
    public List<DeviceVo> devices_3399(ExecRemote execRemote, String ip) throws JSchException, IOException, IllegalAccessException {
        List<DeviceVo> result = new ArrayList<>();
//        for (String ip : ips) {
//            ExecRemote execRemote = new ExecRemote(ip, userName, password, false);
            ExecResult exec = execRemote.exec_new(COMMAND_DEVICE_INFO);
            if (exec.getStates()) {
                List<String> lineResult = exec.getLineResult();
                String head = lineResult.get(0);
                for (int i = 1; i < lineResult.size(); i++) {
                    // 转换行数据
                    DeviceVo deviceVo = lineDataConvert(head, lineResult.get(i));
                    if (null != deviceVo.getContainerId()) {
                        DeviceDockerNetworkVo deviceNetFromDocker = this.getDeviceNetFromDocker(execRemote, deviceVo.getContainerId(), ip);
                        if (Objects.nonNull(deviceNetFromDocker)) {
                            deviceVo.setDeviceIp(deviceNetFromDocker.getIPAddress());
                            deviceVo.setDeviceMac(deviceNetFromDocker.getMacAddress());
                        }
                    }
                    deviceVo.setConIdx(Integer.valueOf(deviceVo.getNames().substring(deviceVo.getNames().length() - 1)));
                    deviceVo.setIp(ip);
                    deviceVo.setWm("1080x1920");
                    result.add(deviceVo);
                }
            }/* else {
                log.warn("「{}」>[{}]命令执行失败: {}", ip, COMMAND_DEVICE_INFO, exec.getResult());
            }*/
        return result;
    }

    /**
     * 实体机信息
     *
     * @param ips
     * @return
     */
    public static List<DeviceVo> deviceMobileReal(List<String> ips) {
        List<DeviceVo> result = new ArrayList<>();
        for (String ip : ips) {
            result.add(DeviceVo.builder().deviceIp(ip).conIdx(1).wm("1020x1920").ip(ip).status("Up")
                    .build());
        }
        return result;
    }

    /**
     * 拉取ui 树
     *
     * @param ip   设备 ip
     * @param port 设备端口
     * @return 返回UI 树在服务器上的文件路径
     * @throws IOException
     */
    public String pullUiTree(String ip, String port) throws IOException {
        ExecLocal execLocal = new ExecLocal();

        String host = ip + ":" + port;

        String commandDeviceConnect = EnvProperty.compile(COMMAND_DEVICE_CONNECT, host);
        execLocal.execCommand(commandDeviceConnect);

        String cmdDeviceUiDump = EnvProperty.compile(COMMAND_DEVICE_UI_TREE_DUMP, host);

        ExecResult execResult = execLocal.execCommand(cmdDeviceUiDump);

        if (!execResult.getStates()) {
            log.error("无法导出 UI 树：{}", execResult.getResult());
            return null;
        }

        String localPath = UI_TREE_FILE_PATH + host.replace(":", "/") + "/";

        // 检查文件夹存在不存在，不存在就创建一个
        File folder = new File(localPath);
        folder.mkdirs();

        String cmdDeviceUiPull = EnvProperty.compile(COMMAND_DEVICE_UI_TREE_PULL, host, localPath);

        ExecResult execResult1 = execLocal.execCommand(cmdDeviceUiPull);

        if (execResult1.getStates()) {
            return localPath + "ui_tree.xml";
        } else {
            log.error("拉取 UI 树失败：{}", execResult1.getResult());

            return null;
        }

    }

    /**
     * 屏幕截屏
     *
     * @param ip   设备 ip
     * @param port 设备端口
     * @return 返回UI 树在服务器上的文件路径
     * @throws IOException
     */
    public String pullScreencap(String ip, String port) throws IOException {
        ExecLocal execLocal = new ExecLocal();

        String host = ip + ":" + port;

        String commandDeviceConnect = EnvProperty.compile(COMMAND_DEVICE_CONNECT, host);
        execLocal.execCommand(commandDeviceConnect);

        String cmdDeviceUiDump = EnvProperty.compile(COMMAND_DEVICE_SCREENCAP_DUMP, host);

        ExecResult execResult = execLocal.execCommand(cmdDeviceUiDump);

        if (!execResult.getStates()) {
            log.error("无法截屏：{}", execResult.getResult());
            return null;
        }

        String localPath = UI_TREE_FILE_PATH + host.replace(":", "/") + "/";

        // 检查文件夹存在不存在，不存在就创建一个
        File folder = new File(localPath);
        folder.mkdirs();

        String cmdDeviceUiPull = EnvProperty.compile(COMMAND_DEVICE_SCREENCAP_PULL, host, localPath);

        ExecResult execResult1 = execLocal.execCommand(cmdDeviceUiPull);

        if (execResult1.getStates()) {
            return localPath + "screen.png";
        } else {
            log.error("拉取屏幕截屏失败：{}", execResult1.getResult());

            return null;
        }

    }

    /**
     * 设置动态代理
     *
     * @param ip   设备 ip
     * @param port 设备端口
     * @throws IOException
     */
//    public boolean setProxyIpAndPort(String ip, String port, Integer proxyPort) throws IOException {
//        ExecLocal execLocal = new ExecLocal();
//        String host = ip + ":" + port;
//        String proxyHost = this.proxyIp + ":" + proxyPort;
//        String commandDeviceConnect = EnvProperty.compile(COMMAND_DEVICE_CONNECT, host);
//        execLocal.execCommand(commandDeviceConnect);
//        String cmdDeviceProxy = EnvProperty.compile(COMMAND_DEVICE_PROXY, host, proxyHost);
//        log.info("cmd:[{}]", cmdDeviceProxy);
//        ExecResult execResult = execLocal.execCommand(cmdDeviceProxy);
//        if (!execResult.getStates()) {
//            log.error("无法设置：{}", execResult.getResult());
//            return false;
//        }
//        log.info("设置代理成功");
//        return true;
//    }

    /**
     * 移除设置动态代理
     *
     * @param ip   设备 ip
     * @param port 设备端口
     * @throws IOException
     */
    public boolean delProxyIpAndPort(String ip, String port) throws IOException {
        ExecLocal execLocal = new ExecLocal();
        String host = ip + ":" + port;
        String commandDeviceConnect = EnvProperty.compile(COMMAND_DEVICE_CONNECT, host);
        execLocal.execCommand(commandDeviceConnect);
        String cmdDeviceProxyDel = EnvProperty.compile(COMMAND_DEVICE_PROXY_DELETED, host);
        ExecResult execResult = execLocal.execCommand(cmdDeviceProxyDel);
        if (!execResult.getStates()) {
            log.error("无法移除代理设置：{}", execResult.getResult());
            return false;
        }
        String cmdDeviceProxyDel2 = EnvProperty.compile(COMMAND_DEVICE_PROXY_DELETED_AND_2, host);
        ExecResult execResult2 = execLocal.execCommand(cmdDeviceProxyDel2);
        if (!execResult2.getStates()) {
            log.error("无法移除代理设置2：{}", execResult.getResult());
            return false;
        }
        log.info("设置移除代理成功");
        return true;
    }

    /**
     * 给安卓手机动态设置参数
     *
     * @param ip   设备 ip
     * @param port 设备端口
     * @throws IOException
     */
    public boolean setProp(String ip, String port, String key, String value) throws IOException {
        ExecLocal execLocal = new ExecLocal();
        String host = ip + ":" + port;
        String commandDeviceConnect = EnvProperty.compile(COMMAND_DEVICE_CONNECT, host);
        execLocal.execCommand(commandDeviceConnect);
        String setprop = EnvProperty.compile(COMMAND_DEVICE_SETPROP, host, key, value);
        ExecResult execResult = execLocal.execCommand(setprop);
        if (!execResult.getStates()) {
            log.error("无法设置参数：{}", execResult.getResult());
            return false;
        }
        log.info("给安卓手机动态设置参数成功");
        return true;
    }

    /**
     * 行数据转换为设备信息
     *
     * @param head     行数据
     * @param lineData 行数据
     * @return 设备信息
     */
    private DeviceVo lineDataConvert(String head, String lineData) throws IllegalAccessException {


        DeviceVo deviceVo = new DeviceVo();
        Class<DeviceVo> deviceVoClass = DeviceVo.class;
        for (Field declaredField : deviceVoClass.getDeclaredFields()) {
            Mapping mapping = declaredField.getAnnotation(Mapping.class);
            if (mapping != null) {
                String field = mapping.field();
                String next = mapping.next();
                int index = head.indexOf(field);
                declaredField.setAccessible(true);
                if (StringUtils.isBlank(next)) {
                    declaredField.set(deviceVo, lineData.substring(index));
                } else {
                    int nextI = head.indexOf(next);
                    declaredField.set(deviceVo, lineData.substring(index, nextI).trim());
                }
                declaredField.setAccessible(false);
            }
        }

        return deviceVo;


    }

    private String[] localSplit(String lineData) {

        // 计算因子 --按3个空格分隔
        int divisor = 3;

        int multiple = multiple(divisor, serialSpaceMaximum(lineData));
        lineData = lineData.replaceAll(String.format("%s{%d,%d}", "\\s", divisor, multiple), "&");

        while (spaceCountNum(lineData) > 18) {
            // 按三个空格来拆分
//            lineData = lineData.replaceAll("\\s{"+(divisor + 1)+","+(divisor + 1)+"}", "   ");
        }

        return lineData.split("&");
    }

    /**
     * 最长连续的空格数
     *
     * @param lineData 行数据
     * @return
     */
    private int serialSpaceMaximum(String lineData) {
        int count = 0;
        int swap = 0;
        char[] chars = lineData.toCharArray();
        for (int i = 0; i < chars.length - 1; i++) {
            if (chars[i] == 32) {
                count += 1;
            } else {
                swap = Math.max(count, swap);
                count = 0;
            }
        }
        return swap;
    }

    /**
     * 最短连续的空格数
     *
     * @param lineData 行数据
     * @return
     */
    private int serialSpaceMinimum(String lineData) {
        int count = 0;
        int swap = Integer.MAX_VALUE;
        char[] chars = lineData.toCharArray();
        for (int i = 0; i < chars.length - 1; i++) {
            if (chars[i] == 32) {
                count += 1;
            } else if (count >= 3) {
                swap = Math.min(count, swap);
                count = 0;
            }
        }
        return swap;
    }

    /**
     * 出现的空格数
     *
     * @param lineData 行数据
     * @return
     */
    private int spaceCountNum(String lineData) {
        int count = 0;
        char[] chars = lineData.toCharArray();
        for (int i = 0; i < chars.length - 1; i++) {
            if (chars[i] == 32) {
                count += 1;
            }
        }
        return count;
    }

    /**
     * 找到divisor距（scope - divisor）最大的倍数
     *
     * @param divisor 除数
     * @param scope   被除数范围
     * @return
     */
    private int multiple(int divisor, int scope) {
        for (int i = scope - divisor; i >= divisor; i--) {
            if (i % divisor == 0) {
                return i;
            }
        }
        return divisor;
    }

    /**
     * 追加 daemon
     *
     * @param ip
     * @throws JSchException
     * @throws IOException
     */
    public void daemonAppend(String ip) throws JSchException, IOException, SftpException {


        ClassPathResource classPathResource = new ClassPathResource("script/refrush_daemon.sh");
        InputStream inputStream = classPathResource.getInputStream();

        log.info("将shell执行脚本拷贝到节点");

        ExecRemote execScp = new ExecRemote(ip, env.getNodeUser(), env.getNodePsw(), false);
        ChannelSftp channelSftp = execScp.buildScpClient();
        channelSftp.put(inputStream, "/home/" + env.getNodeUser() + "/refrush_daemon.sh");
        channelSftp.quit();
        inputStream.close();

        log.info("执行 shell 脚本");
        ExecRemote execRemote = new ExecRemote(ip, env.getNodeUser(), env.getNodePsw(), false);
        ExecResult exec = execRemote.exec("sh /home/" + env.getNodeUser() + "/refrush_daemon.sh");

        if (!exec.getStates()) {
            String result2 = exec.getResult();
            log.info("执行结果 2 :{}", result2);
            throw new BusinessException("脚本执行失败");
        }

        // TODO 删除临时脚本

    }

    /**
     * 追加 daemon
     *
     * @param ip
     * @throws JSchException
     * @throws IOException
     */
    public void daemonAppend4Local(String ip) throws JSchException, IOException, InterruptedException {
        ExecLocal execLocal = new ExecLocal();
        ClassPathResource classPathResource = new ClassPathResource("script/refrush_daemon.sh");
        InputStream inputStream = classPathResource.getInputStream();
        Path tempFile = Files.createTempFile("cat_daemon", ".sh");
//        File file = new File("/tmp/refrush_daemon.sh");
//        Path tempFile = Files.createFile(file.toPath());
        Files.copy(inputStream, tempFile, StandardCopyOption.REPLACE_EXISTING);
        String path = tempFile.getParent() + "/" + tempFile.getFileName();
        log.info("指定的 daemon 的脚本文件路径：{}", path);
        execLocal.execCommand("sudo cat " + path + " | ssh -tt " + env.getNodeUser() + "@" + ip + " bash");
    }

    /**
     * 拉取镜像
     *
     * @param ip
     * @param imgName
     * @param imgVersion
     * @throws JSchException
     * @throws IOException
     */
    public ExecResult pullImages(String ip, String imgName, String imgVersion) throws JSchException, IOException {

        ExecRemote execRemote = new ExecRemote(ip, env.getNodeUser(), env.getNodePsw(), false);

        return execRemote.exec(EnvProperty.multiParam(COMMAND_PULL_IMAGES, imgName, imgVersion));
    }

    /**
     * 执行远程命令
     * 通过SSH协议连接到指定的IP和端口，并在远程机器上执行给定的命令
     *
     * @param ip      远程主机的IP地址
     * @param command 要在远程主机上执行的命令
     */
    public void executeRemoteCommand(String ip, String command) throws Exception {
        ExecRemote execRemote = new ExecRemote(ip, env.getNodeUser(), env.getNodePsw(), false);
        ExecResult execResult = execRemote.exec(command);
        if (!execResult.getStates()) {
            String result = execResult.getResult();
            log.info("执行结果  :{}", result);
            throw new BusinessException("命令执行失败");
        }
    }
}
