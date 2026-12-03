package cn.callfans.mobile.server.impl.forest.client;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.server.impl.forest.cmdexec.ExecResult;
import cn.callfans.mobile.server.impl.forest.cmdexec.remote.ExecRemote;
import com.alibaba.fastjson.JSON;
import com.jcraft.jsch.JSchException;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.util.Objects;

@Slf4j
public class ArmServerClient {

    /**
     * 获取MAC地址
     *
     * @param ip          目标服务器
     * @return 处理结果
     * @throws JSchException
     * @throws IOException
     */
    public static String getMac(String userName, String password, String ip, ArmChipEnum chip) {
        ExecRemote execMappingRemote = new ExecRemote(ip, userName, password, false);
        ExecResult exec = null;
        log.info("获取IP：【{}】MAC地址", ip);
        try {
            switch (chip) {
                case ARM_3588 -> {
                    exec = execMappingRemote.exec("cat /sys/class/net/eth0/address");
                }
                case AIBOX_L02 -> {
                    exec = execMappingRemote.exec("cat /sys/class/net/ethUSB0/address");
                }
                default -> {

                    }
                }
            } catch (JSchException | IOException e) {
                log.error("获取mac地址失败");
        } finally {
            execMappingRemote.allCloseChannel();
        }
        log.info("端口处理结果：[{}]", JSON.toJSONString(exec));
        if (!Objects.isNull(exec) && exec.getStates()) {

            return exec.getResult().replace("\n", "");
        }
        return null;
    }
}
