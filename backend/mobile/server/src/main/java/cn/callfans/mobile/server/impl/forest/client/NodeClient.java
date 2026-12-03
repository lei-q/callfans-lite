package cn.callfans.mobile.server.impl.forest.client;

import cn.callfans.commons.annotation.Mapping;
import cn.callfans.mobile.server.impl.forest.client.constant.NodeCommandConstant;
import cn.callfans.mobile.server.impl.forest.cmdexec.ExecResult;
import cn.callfans.mobile.server.impl.forest.cmdexec.remote.ExecRemote;
import cn.callfans.mobile.server.impl.forest.client.vo.MemoryVo;
import cn.callfans.mobile.server.impl.forest.client.vo.PartitionVo;
import cn.callfans.mobile.server.impl.forest.client.vo.SystemInfoVo;
import cn.callfans.mobile.server.config.api.ArmBean;
import cn.callfans.mobile.api.service.notice.param.NotifySystemRespVo.CpuInfo;
import cn.callfans.commons.exception.BusinessException;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.spring.SpringUtil;
import cn.callfans.mobile.server.impl.forest.client.monitor.SftpMonitor;
import cn.callfans.mobile.server.impl.forest.client.param.NodeJobParam;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.enums.OperateEnum_ARM;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.util.concurrent.ListenableFutureCallback;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;


@Slf4j
public class NodeClient {

//    private String nodeUser = "inkfish";
//    private String nodePawd = "iot123456";

//    private String bmcDefaultUrl = "/cgi-bin/bmcc.cgi";

    private ThreadPoolTaskExecutor threadPool;

    public NodeClient() {
        this.threadPool = SpringUtil.getBean("mobile-thread");
    }

    /**
     * 检查是否已经安装nfs-client
     * @param execRemote 节点会话信息
     * @return true 已挂载
     * @throws JSchException
     * @throws IOException
     */
    public static Boolean isInstallMountClient(ExecRemote execRemote) throws JSchException, IOException {
        ExecResult exec = execRemote.exec(NodeCommandConstant.NODE_MOUNT_CLIENT_CHECK);
        if (exec.getStates()) {
            String result = exec.getResult();
            return StrUtil.isNotBlank(result);
        }
        return false;
    }


    /**
     * 获取外部磁盘总内存大小
     * @param execRemote 节点会话信息
     * @return Size 外部磁盘大小
     * @throws JSchException
     * @throws IOException
     */
    public static String getPartitionsSize(ExecRemote execRemote) throws JSchException, IOException {
        ExecResult exec = execRemote.exec(NodeCommandConstant.SYSTEM_TOTAL_PARTITIONS_SIZE);
        if (exec.getStates()) {
            return exec.getResult().trim();
        }
        throw new BusinessException("获取外部磁盘总内存大小失败");
    }

    /**
     * 获取外部磁盘使用百分比
     * @param execRemote 节点会话信息
     * @return Size 外部磁盘使用百分比结果
     * @throws JSchException
     * @throws IOException
     */
    public static String getPartitionsUse(ExecRemote execRemote) throws JSchException, IOException {
        ExecResult exec = execRemote.exec(NodeCommandConstant.SYSTEM_USE_PARTITIONS_SIZE);
        if (exec.getStates()) {
            return exec.getResult().trim();
        }
        throw new BusinessException("获取外部磁盘使用百分比失败");
    }

    /**
     * 检查是否已经安装nfs-Server
     * @param execRemote 节点会话信息
     * @return true 已挂载
     * @throws JSchException
     * @throws IOException
     */
    public static Boolean isInstallMountServer(ExecRemote execRemote) throws JSchException, IOException {
        ExecResult exec = execRemote.exec(NodeCommandConstant.NODE_MOUNT_SERVER_CHECK);
        log.info("exec:{}", JSON.toJSONString(exec));
        if (exec.getStates()) {
            String result = exec.getResult();
            return StrUtil.isNotBlank(result);
        }
        return false;
    }

    /**
     * 安装nfs-Server
     *
     * @param execRemote 节点会话信息
     * @throws JSchException
     * @throws IOException
     */
    public static Boolean installMountServer(ExecRemote execRemote, String mount_dir) throws JSchException, IOException, SftpException {
        pushFile(execRemote, "nftserver_init.sh");
        ExecResult exec = execRemote.exec(NodeCommandConstant.INSTALL_NFS_SEVER.concat(mount_dir));
        log.info("exec:{}", JSON.toJSONString(exec));
        ExecResult serverState = execRemote.exec(NodeCommandConstant.NODE_MOUNT_SERVER_CHECK);
        log.info("exec1:{}", JSON.toJSONString(serverState));
        if (exec.getStates() && serverState.getStates()) {
            int i = Integer.parseInt(serverState.getResult().trim());
            return i >= 1;
        } else {
            throw new BusinessException(exec.getResult()+serverState.getResult());
        }
    }

    /**
     * 解除挂载
     * @param execRemote
     * @param mountDir
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public static Boolean UMOUNT_DIR(ExecRemote execRemote, String mountDir) throws JSchException, IOException {
        ExecResult exec = execRemote.exec(NodeCommandConstant.UMOUNT_DIR.replace("{mount_path}", mountDir));
        return exec.getStates();
    }


    public static List<String> getNetwork(ExecRemote execRemote) throws JSchException, IOException {
        ExecResult exec = execRemote.exec(NodeCommandConstant.NETWORK_STATUS);
        return getRandomNetSpeed(exec);
    }

    /**
     * 备份数据文件
     * @param execRemote
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public static ExecResult backup_android(ExecRemote execRemote, String fileName) throws JSchException, IOException, SftpException {
        pushFile(execRemote, "back_android.sh");
        return execRemote.exec(String.format(NodeCommandConstant.BACKUP_NODE_ANDROID, fileName));
    }


    /**
     * 删除备份数据文件
     * @param execRemote
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public static Boolean rm_backup_android(ExecRemote execRemote, String fileName) throws JSchException, IOException {
        return execRemote.exec(String.format(NodeCommandConstant.RM_BACKUP_NODE_ANDROID, fileName)).getStates();
    }

    /**
     * 转移备份数据文件
     * @param execRemote
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public static Boolean cp_backup_android(ExecRemote execRemote, String oldFilePath, String outFilePath) throws JSchException, IOException {
        return execRemote.exec(String.format(NodeCommandConstant.CP_FILE_TO_OUT, oldFilePath, outFilePath)).getStates();
    }

    /**
     * 安装nfs-client
     * @param execRemote 节点会话信息
     * @param mount_info  挂载服务磁盘位置 x.x.x.x:/dir
     * @param client_mount_dir 客户点挂载磁盘位置 /dir
     * @throws JSchException
     * @throws IOException
     */
    public static Boolean installMountClient(ExecRemote execRemote,String mount_info, String client_mount_dir) throws JSchException, IOException, SftpException {
        pushFile(execRemote, "nftclient_init.sh");
        ExecResult exec = execRemote.exec(NodeCommandConstant.INSTALL_NFS_CLIENT.concat(mount_info.concat(" ").concat(client_mount_dir)));
        if (exec.getStates()) {
            String result = exec.getResult();
            return StrUtil.isNotBlank(result);
        }
        return true;
    }

    /**
     * 获取系统信息及版本
     * @param execRemote
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public static SystemInfoVo getSystemInfo(ExecRemote execRemote) throws JSchException, IOException {
        ExecResult exec = execRemote.exec(NodeCommandConstant.NODE_SYSTEM_INFO);
        /*
        NAME="Ubuntu"
        VERSION="18.04.6 LTS (Bionic Beaver)"
        ID=ubuntu
        ID_LIKE=debian
        PRETTY_NAME="Ubuntu 18.04.6 LTS"
        VERSION_ID="18.04"
        HOME_URL="https://www.ubuntu.com/"
        SUPPORT_URL="https://help.ubuntu.com/"
        BUG_REPORT_URL="https://bugs.launchpad.net/ubuntu/"
        PRIVACY_POLICY_URL="https://www.ubuntu.com/legal/terms-and-policies/privacy-policy"
        VERSION_CODENAME=bionic
        UBUNTU_CODENAME=bionic
         */
        if (exec.getStates()) {
            // TODO 修改 exec.getLineResult()
            String[] split = exec.getResult().split("\r\n");
            StringBuilder sb = new StringBuilder().insert(0, "{");
            for (int i = 0; i < split.length; i++) {
                String s = split[i].trim();
                String[] split1 = s.split("=");
                for (int i1 = 0; i1 < split1.length; i1++) {
                    String s1 = split1[i1];
                    if (!s1.startsWith("\"")) {
                        s1 = "\"".concat(s1);
                    }
                    if (!s1.endsWith("\"")) {
                        s1 = s1.concat("\"");
                    }
                    if (i1 != split1.length - 1) {
                        s1 = s1.concat(":");
                    } else if (i != split.length - 1) {
                        s1 = s1.concat(",");
                    }
                    sb.append(s1);
                }
            }
            sb.append("}");
            return JSONObject.parseObject(sb.toString(), SystemInfoVo.class);
        }
        throw new BusinessException("获取系统信息失败");
    }

    /**
     * 获取实时内存信息
     * @param execRemote
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public static MemoryVo getMemory(ExecRemote execRemote) throws JSchException, IOException, IllegalAccessException {
        ExecResult execResult = execRemote.exec(NodeCommandConstant.MEMORY_INFO);
        if (execResult.getStates()) {
            List<String> lineResult = execResult.getLineResult();
            String head = lineResult.get(0);
            return lineDataConvert(head, lineResult.get(1));
        }
        throw new BusinessException("获取系统运行内存信息失败");
    }

    /**
     * 获取CPU信息
     * @param execRemote
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public static List<CpuInfo> getCpu(ExecRemote execRemote) throws JSchException, IOException, IllegalAccessException {
        ExecResult execResult = execRemote.exec(NodeCommandConstant.CPU_INFO);
        if (execResult.getStates()) {
            List<String> lineResult = execResult.getLineResult();
            String head = lineResult.get(0);
           return List.of(cpuLineDataConvert(head, lineResult.get(1)));
        }
        throw new BusinessException("获取系统CPU信息失败");
    }

    /**
     * 获取CPU信息
     * @param execRemote
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public static List<CpuInfo> getCpu(String execRemote) throws JSchException, IOException, IllegalAccessException {
        List<CpuInfo> cpuInfos = new ArrayList<>();
        for (int i1 = 0; i1 < 4; i1++) {
            int j = (int) (Math.random() * 50 + 1);
            cpuInfos.add(CpuInfo.builder().cpuNo("CPU"+i1).percentage(j + "%").build());
        }
        return cpuInfos;
    }

    /**
     * 获取硬盘信息
     * @param execRemote
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public static List<PartitionVo> getPartitions(ExecRemote execRemote) throws JSchException, IOException, IllegalAccessException {
        ExecResult execResult = execRemote.exec(NodeCommandConstant.PARTITIONS_INFO);
        if (execResult.getStates()) {
            List<PartitionVo> vos = new ArrayList<>();
            List<String> lineResult = execResult.getLineResult();
            String head = lineResult.get(0);
            for (int i = 1; i < lineResult.size(); i++) {
                PartitionVo partitionVo = lineDataConvert2(head, lineResult.get(i));
                if (partitionVo.getType().contains("tmpfs") || partitionVo.getType().contains("overlay")/* || partitionVo.getType().contains("nfs4")*/) {continue;}
                vos.add(partitionVo);
            }
            return vos;
        }
        throw new BusinessException("获取硬盘信息失败：" + execRemote.getHost());
    }


    public static void main(String[] args) throws JSchException, SftpException, IOException {
        ExecRemote execRemote = new ExecRemote("10.0.2.213","callfans", "Admin@123", false);
//        installMountServer(execRemote, "/starmap/nas");
        installMountClient(execRemote, "10.0.2.211:/starmap/nas", "/mnt/nas");
//        List<PartitionVo> info = null;
//        SystemInfoVo systemInfo;
//        Boolean install = Boolean.FALSE;
//        String partitionsSize;
//        try {
////           info = getPartitions(execRemote);
//            systemInfo = getSystemInfo(execRemote);
////            install = isInstallMountServer(execRemote);
//            partitionsSize = getPartitionsSize(execRemote);
//        } catch (JSchException | IOException e) {
//            throw new RuntimeException(e);
//        } /*catch (IllegalAccessException e) {
//            throw new RuntimeException(e);
//        } */finally {
//            execRemote.allCloseChannel();
//        }
////        System.out.println(install);
//        System.out.println(JSON.toJSONString(partitionsSize));
    }

    /**
     * 行数据转换为内存信息
     *
     * @param head     行数据
     * @param lineData 行数据
     * @return 设备信息
     */
    public static MemoryVo lineDataConvert(String head, String lineData) throws IllegalAccessException {
        MemoryVo memoryVo = new MemoryVo();
        Class<MemoryVo> memoryClass = MemoryVo.class;
        for (Field declaredField : memoryClass.getDeclaredFields()) {
            Mapping mapping = declaredField.getAnnotation(Mapping.class);
            if (mapping != null) {
                String field = mapping.field();
                String next = mapping.next();
                int index = head.indexOf(field);
                if (field.equals("used")) index-=1;
                declaredField.setAccessible(true);
                if (org.apache.commons.lang3.StringUtils.isBlank(next)) {
                    declaredField.set(memoryVo, lineData.substring(index).trim());
                } else {
                    int nextI = head.indexOf(next);
                    if (field.equals("used")) nextI-=2;
                    declaredField.set(memoryVo, lineData.substring(index, nextI).trim());
                }
                declaredField.setAccessible(false);
            }
        }
        return memoryVo;
    }

    /**
     * 行数据转换为Cpu信息
     *
     * @param head     行数据
     * @param lineData 行数据
     * @return 设备信息
     */
    public static CpuInfo cpuLineDataConvert(String head, String lineData) throws IllegalAccessException {
        CpuInfo cpu = new CpuInfo();
        Class<CpuInfo> cpuClass = CpuInfo.class;
        for (Field declaredField : cpuClass.getDeclaredFields()) {
            Mapping mapping = declaredField.getAnnotation(Mapping.class);
            if (mapping != null) {
                String field = mapping.field();
                String next = mapping.next();
                int index = head.indexOf(field);
                declaredField.setAccessible(true);
                if (org.apache.commons.lang3.StringUtils.isBlank(next)) {
                    declaredField.set(cpu, lineData.substring(index).trim());
                } else {
                    int nextI = head.indexOf(next);
                    declaredField.set(cpu, lineData.substring(index, nextI).trim());
                }
                declaredField.setAccessible(false);
            }
        }
        return cpu;
    }

    /**
     * 行数据转换为内存信息
     *
     * @param head     行数据
     * @param lineData 行数据
     * @return 设备信息
     */
    public static PartitionVo lineDataConvert2(String head, String lineData) throws IllegalAccessException {
        PartitionVo memoryVo = new PartitionVo();
        Class<PartitionVo> memoryClass = PartitionVo.class;
        for (Field declaredField : memoryClass.getDeclaredFields()) {
            Mapping mapping = declaredField.getAnnotation(Mapping.class);
            if (mapping != null) {
                String field = mapping.field();
                String next = mapping.next();
                int index = head.indexOf(field);
                declaredField.setAccessible(true);
                if (org.apache.commons.lang3.StringUtils.isBlank(next)) {
                    declaredField.set(memoryVo, lineData.substring(index).trim());
                } else {
                    int nextI = head.indexOf(next);
                    declaredField.set(memoryVo, lineData.substring(index, nextI).trim());
                }
                declaredField.setAccessible(false);
            }
        }
        return memoryVo;
    }


    /**
     * 重新推送脚本到节点及重启websocket服务
     * @param nodeIp 节点ip
     * @param targetIp 目标ip
     * @param loopNum websocket服务数量
     * @throws IOException
     * @throws JSchException
     * @throws SftpException
     */
    public void portWebSocketMapping(String scriptName, String nodeIp, String targetIp, String loopNum, String nodeUser, String nodePawd) throws IOException, JSchException, SftpException {
        log.info("加载 {}", scriptName);
        ClassPathResource classPathResource = new ClassPathResource("shell_sh/".concat(scriptName));
        InputStream inputStream = classPathResource.getInputStream();
        log.info("将shell执行脚本拷贝到节点");
        ExecRemote execScp = new ExecRemote(nodeIp, nodeUser, nodePawd, false);
        ChannelSftp channelSftp = execScp.buildScpClient();
        channelSftp.put(inputStream, "/home/"+nodeUser+"/".concat(scriptName));
        channelSftp.quit();
        inputStream.close();
        log.info("执行 shell 脚本");
        ExecRemote execRemote = new ExecRemote(nodeIp, nodeUser, nodePawd, false);
        ExecResult execResult = execRemote.exec("sh /home/"+ nodeUser+ "/"+ scriptName +" "+ nodeIp+ " "+targetIp+ " "+loopNum);
        if (execResult.getStates()) {
            log.info("重启脚本已执行");
        }
    }

    /**
     * 重启websocket服务
     * @param param 任务信息
     * @throws IOException
     * @throws JSchException
     */
    public static Boolean portWebSocketMapping_3588(NodeJobParam param) throws IOException, JSchException {
        log.info("执行 shell 脚本");
        ExecRemote execRemote = new ExecRemote(param.getNodeIp(), param.getNodeUser(), param.getNodePasd(), false);
        ExecResult execResult = execRemote.exec("sh /home/"+ param.getNodeUser()+ "/"+ param.getScriptName() +" "+ param.getNodeIp()
                + " "+param.getTargetIp()+ " "+param.getLoopNum());
        if (execResult.getStates()) {
            log.info("重启脚本已执行");
            return true;
        }
        return false;
    }
    /**
     * 重新推送启动脚本到节点及重启websocket服务
     * @param scriptName
     * @param nodeIp
     * @param nodeUser
     * @param nodePawd
     * @param localPort
     * @param targetIp
     * @return
     * @throws IOException
     * @throws JSchException
     */
    public static Boolean portWebSocketMapping_3588(String scriptName, String nodeIp, String nodeUser, String nodePawd, String localPort, String targetIp) throws IOException, JSchException {
        ExecRemote execRemote = new ExecRemote(nodeIp, nodeUser, nodePawd, false);
        ExecResult execResult = execRemote.exec("/opt/arm/venv/bin/python /opt/arm/"+ scriptName +" "+ nodeIp+ ":"+ localPort +" "+targetIp+":5555 &");
        return execResult.getStates();
    }
    /**
     * 真机启动
     * @param param
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public static Boolean portWebSocketMapping_Real(NodeJobParam param) throws JSchException, IOException {
        ExecRemote execRemote = new ExecRemote(param.getNodeIp(), param.getNodeUser(), param.getNodePasd(), false);
        ExecResult execResult = execRemote.exec("python3 /home/"+ param.getNodeUser()+ "/"+ param.getScriptName() +" "+ param.getNodeIp()
                + ":"+ param.getLocalPort() +" "+param.getTargetIp()+":5555 &");
        if (execResult.getStates()) {
            return true;
        }
        return false;
    }

    /**
     * 重新推送启动脚本到节点及重启websocket服务
     *
     * @param nodeIp   节点ip
     * @param targetIp 目标ip
     * @throws IOException
     * @throws JSchException
     * @throws SftpException
     */
    public static Boolean portWebSocketMapping_3399(String scriptName, String nodeIp, String nodeUser, String nodePawd, String localPort, String targetIp) throws IOException, JSchException {
        log.info("执行 shell 脚本");
        ExecRemote execRemote = new ExecRemote(nodeIp, nodeUser, nodePawd, true);
        ExecResult execResult = execRemote.exec("python3 /home/"+ nodeUser+ "/"+ scriptName +" "+ nodeIp+ ":"+ localPort +" "+targetIp+":5555 &");
        if (execResult.getStates()) {
            log.info("重启脚本已执行");
            return true;
        }
        return false;
    }

    /**
     * 推脚本到服务节点
     * @param scriptNames 脚本名称集合
     * @param nodeIp 节点Ip
     * @param nodeUser 节点用户
     * @param pass 节点用户密码
     * @throws IOException
     * @throws JSchException
     * @throws SftpException
     */
    public static Boolean pushScriptJob_3399(String nodeIp, String nodeUser, String pass, String... scriptNames) throws IOException,
            JSchException, SftpException {
        for (String scriptName : scriptNames) {
            ExecRemote execScp = new ExecRemote(nodeIp, nodeUser, pass, false);
            pushFile(execScp, "shell_sh/".concat(scriptName));
            if (scriptName.equals("init_3399_websocket.sh")) {
                ExecRemote execRemote = new ExecRemote(nodeIp, nodeUser, pass, false);
                ExecResult execResult = execRemote.exec("sh /home/" + nodeUser + "/" + scriptName);
                if (execResult.getStates()) {
                    log.info("init_3399_websocket.sh 脚本已执行");
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 推送文件到用户目录下
     * @param scriptName 脚本名
     * @throws IOException
     * @throws JSchException
     * @throws SftpException
     */
    public static void pushFile(ExecRemote execRemote, String scriptName) throws IOException, JSchException, SftpException {
        log.info("加载脚本文件：{}", scriptName);
        ClassPathResource classPathResource = new ClassPathResource("script/".concat(scriptName));
        InputStream inputStream = classPathResource.getInputStream();
        log.info("将执行脚本拷贝到节点");
        ChannelSftp channelSftp = execRemote.buildScpClient();
        channelSftp.put(inputStream, "/home/"+ execRemote.getUser() + "/" + scriptName);
        channelSftp.quit();
        inputStream.close();
        log.info("脚本文件拷贝到节点完成");
    }

    /**
     * 推送Python 脚本
     * @param param 任务信息
     */
    public static Boolean pushScriptJob_3588(NodeJobParam param) throws JSchException, IOException, SftpException {
        ExecRemote mkdirRemote = new ExecRemote(param.getNodeIp(), param.getNodeUser(), param.getNodePasd(), true);
        ExecResult mkdirResult = mkdirRemote.exec(" mkdir /opt/arm/");
        if (mkdirResult.getStates()) {
            log.info("加载 arm_env.zip");
            File file = new File("/home/swift/arm/arm_env.zip");
            InputStream inputStream= new FileInputStream(file);
            log.info("将arm_env.zip拷贝到节点");
            ExecRemote execScp = new ExecRemote(param.getNodeIp(), param.getNodeUser(), param.getNodePasd(), true);
            ChannelSftp channelSftp = execScp.buildScpClient();
            channelSftp.put(inputStream, "/opt/arm/arm_env.zip", new SftpMonitor(file.length()));
            channelSftp.quit();
            inputStream.close();
            log.info("执行 arm_env.zip 解压");
            ExecRemote execRemote = new ExecRemote(param.getNodeIp(), param.getNodeUser(), param.getNodePasd(), true);
            ExecResult execResult = execRemote.exec("unzip -o -d / /opt/arm/arm_env.zip");
            if (execResult.getStates()) {
                log.info("arm_env.zip 解压已执行");
                return true;
            }
        }
        return false;
    }


    /**
     *
     * @param node
     */
    public void syncNodeRunStatus(ArmBean armBean, OperateEnum_ARM stateEnum, ArmNodes node, Runnable runnable) {

        threadPool.submitListenable(() -> armBean.restartOrStartOrStopNode(stateEnum, node.getNodeCode().toString()))
                .addCallback(new ListenableFutureCallback<Boolean>() {
            @Override
            public void onFailure(Throwable throwable) {
                log.error("节点重启失败：{}", throwable.getMessage());
            }
            @Override
            public void onSuccess(Boolean aBoolean) {
                runnable.run();
            }
        });
    }


    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class NodeEvent {

        /**
         * 节点IP
         */
        private String ip;
        /**
         * 设备端口
         */
        private String port;
        /**
         * 设备WEBSOCKET端口
         */
        private String targetPort;
        /**
         * 操作结果
         */
        private Boolean operationResult;
        /**
         * pid
         */
        private String pid;

        /**
         * 处理结果
         */
        private String resultMsg;
    }

    public static List<String> getRandomNetSpeed(ExecResult exec){
        List<String> list = new ArrayList<>();
        if (!exec.getStates()) {
            log.info("输出当前文件到netspeed.txt文件中");
            return list;
        }
        if (null != exec.getLineResult() && !exec.getLineResult().isEmpty()) {
            list.addAll(exec.getLineResult());
        }
        return list;
    }
}
