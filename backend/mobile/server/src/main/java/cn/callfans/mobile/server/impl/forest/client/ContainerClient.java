package cn.callfans.mobile.server.impl.forest.client;


import cn.callfans.mobile.server.impl.forest.cmdexec.ExecResult;
import cn.callfans.mobile.api.service.device.dto.DeviceNodeArmInfoDTO;
import cn.hutool.extra.spring.SpringUtil;
import cn.callfans.mobile.server.impl.forest.cmdexec.remote.ExecRemote;
import cn.callfans.commons.exception.BusinessException;
import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.util.concurrent.ListenableFutureCallback;

import java.io.IOException;
import java.io.InputStream;

/**
 * 容器管理客户端
 *
 * @author lay
 */
@Slf4j
public class ContainerClient {

    /**
     * 容器重启指令
     */
    public static final String COMMAND_CONTAINER_REBOOT = "docker restart ";
    /**
     * 容器停止指令
     */
    public static final String COMMAND_CONTAINER_STOP = "docker stop ";
    /**
     * 容器移出指令
     */
    private static final String COMMAND_CONTAINER_RM = "docker rm ";
    /**
     * 容器开始指令
     */
    private static final String COMMAND_CONTAINER_START = "docker start ";
    /**
     * 创建容器指令
     */
    private static final String COMMAND_CONTAINER_RUN = "docker run -itd --hostname={containerName} --name={containerName} -v /data/android_data/data_{num}:/data  --network={networkName} --ip={androidIp} {imagesName}:{tag}";

    private EnvProperty env = new EnvProperty();

    private final ThreadPoolTaskExecutor threadPool;

    public ContainerClient() {
        this.threadPool = SpringUtil.getBean("mobile-thread"/*ThreadPoolTaskExecutor.class*/);
    }


    /**
     * 重启容器 - 异步
     *
     * @return
     */
    public void asynReboot(DeviceNodeArmInfoDTO dto, Runnable runnable) {

        ExecRemote execRemote = new ExecRemote(dto.getNodeIp(), dto.getNodeUser(), dto.getNodePasswd(), false);

        threadPool.submitListenable(() -> execRemote.exec(COMMAND_CONTAINER_REBOOT + dto.getDeviceCode()))
                .addCallback(new ListenableFutureCallback<ExecResult>() {
                    @Override
                    public void onFailure(Throwable throwable) {

                    }

                    @Override
                    public void onSuccess(ExecResult execResult) {
                        runnable.run();
                    }
                });
    }

    /**
     * 停止容器
     *
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public ExecResult stop(DeviceNodeArmInfoDTO dto) throws JSchException, IOException {

        ExecRemote execRemote = new ExecRemote(dto.getNodeIp(), dto.getNodeUser(), dto.getNodePasswd(), false);

        return execRemote.exec(COMMAND_CONTAINER_STOP + dto.getDeviceCode());

    }
    /**
     * 移出容器
     *
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public ExecResult rm(DeviceNodeArmInfoDTO dto) throws JSchException, IOException {

        ExecRemote execRemote = new ExecRemote(dto.getNodeIp(), dto.getNodeUser(), dto.getNodePasswd(), false);

        return execRemote.exec(COMMAND_CONTAINER_RM + dto.getDeviceCode());

    }

    /**
     * 停止容器 - 异步
     *
     * @return
     */
    public void asynStop(DeviceNodeArmInfoDTO dto, Runnable runnable) {

        ExecRemote execRemote = new ExecRemote(dto.getNodeIp(), dto.getNodeUser(), dto.getNodePasswd(), false);

        threadPool.submitListenable(() -> execRemote.exec(COMMAND_CONTAINER_STOP + dto.getDeviceCode()))
                .addCallback(new ListenableFutureCallback<ExecResult>() {
                    @Override
                    public void onFailure(Throwable throwable) {
                        log.error("【{}】设备关机失败", dto.getNodeIp());
                        log.error("具体原因：", throwable);
                    }

                    @Override
                    public void onSuccess(ExecResult execResult) {
                        try {
                            runnable.run();
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    }
                });

    }

    /**
     * 启动容器
     *
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public ExecResult start(DeviceNodeArmInfoDTO dto) throws JSchException, IOException {

        ExecRemote execRemote = new ExecRemote(dto.getNodeIp(), dto.getNodeUser(), dto.getNodePasswd(), false);

        return execRemote.exec(COMMAND_CONTAINER_START + dto.getDeviceCode());

    }


    /**
     * 创建并启动容器
     *
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public ExecResult runForScript(String deviceIp, String nodeIp, String imageName, Integer sn) throws JSchException, IOException, SftpException {

        log.info("加载container_run.sh");

        ClassPathResource classPathResource = new ClassPathResource("script/container_run.sh");
        InputStream inputStream = classPathResource.getInputStream();

        log.info("将shell执行脚本拷贝到节点");

        ExecRemote execScp = new ExecRemote(nodeIp, env.getNodeUser(), env.getNodePsw(), false);
        ChannelSftp channelSftp = execScp.buildScpClient();
        channelSftp.put(inputStream, "/home/"+env.getNodeUser()+"/container_run.sh");
        channelSftp.quit();
        inputStream.close();

        log.info("执行 shell 脚本");
        ExecRemote execRemote = new ExecRemote(nodeIp, env.getNodeUser(), env.getNodePsw(), false);
        ExecResult exec = execRemote.exec("sh /home/"+env.getNodeUser()+"/container_run.sh " + imageName + " " + sn + " " + " " + deviceIp);

        if(!exec.getStates()){
            String result2 = exec.getResult();
            log.info("执行结果 2 :{}", result2);
            throw new BusinessException("脚本执行失败");
        }

        return exec;

    }

    public static void main(String[] args) {
        int sn = 6;
        String network = "android_macvlan";
        String deviceIp = "172.25.10.12";
        String imagesName = "rk3588";
        String tag = "1.0";
        String s = EnvProperty.multiParam(COMMAND_CONTAINER_RUN, "con_" + sn, String.valueOf(sn), network, deviceIp, imagesName, tag);

        System.out.println("s = " + s);
    }

    /**
     * 启动容器 - 异步
     *
     * @return
     */
    public void asynStart(DeviceNodeArmInfoDTO dto, Runnable runnable) {

        ExecRemote execRemote = new ExecRemote(dto.getNodeIp(), dto.getNodeUser(), dto.getNodePasswd(), false);

        threadPool.submitListenable(() -> execRemote.exec(COMMAND_CONTAINER_START + dto.getDeviceCode()))
                .addCallback(new ListenableFutureCallback<ExecResult>() {
                    @Override
                    public void onFailure(Throwable throwable) {
                        log.error("启动容器失败：", throwable);
                    }

                    @Override
                    public void onSuccess(ExecResult execResult) {
                        runnable.run();
                    }
                });

    }

}
