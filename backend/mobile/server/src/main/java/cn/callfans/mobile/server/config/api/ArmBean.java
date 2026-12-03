package cn.callfans.mobile.server.config.api;

import cn.callfans.mobile.server.impl.forest.client.param.DeviceRestartParam;
import cn.callfans.mobile.api.enums.OperateEnum_ARM;
import cn.hutool.core.net.NetUtil;
import cn.hutool.extra.spring.SpringUtil;
import cn.callfans.mobile.server.impl.forest.client.param.NodeJobParam;
import cn.callfans.mobile.api.entities.ArmNodes;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.io.IOException;
import java.util.List;

public abstract class ArmBean {

    private ThreadPoolTaskExecutor threadPool;

    protected Boolean ping;

    protected String nodeUser;

    protected String nodePass;

    public abstract List<ArmNodes> getNodes();

    public abstract void makeNodeIps();

    /**
     * 推送投屏相关文件
     *
     * @param param 任务入参
     * @throws JSchException
     * @throws SftpException
     * @throws IOException
     */
    public abstract void pushScript(NodeJobParam param) throws JSchException, SftpException, IOException;

    /**
     * 重启投屏服务
     * @param param 任务入参
     * @return 任务结果
     * @throws JSchException
     * @throws SftpException
     * @throws IOException
     */
    public abstract Boolean restartMapping(NodeJobParam param) throws JSchException, IOException ;

    /**
     * 重启节点
     * @param operation
     * @return
     */
    public abstract Boolean restartOrStartOrStopNode(OperateEnum_ARM operation, String nodeCodes);

    public abstract void updatePhoneRunningState(DeviceRestartParam param);

    public boolean conn(String armIp) {
        return /*(Ipv4Util.isInnerIP(armIp) &&*/ NetUtil.ping(armIp);
    }

    public ThreadPoolTaskExecutor getThreadPool() {
        if (threadPool == null) {
            threadPool = SpringUtil.getBean("mobile-thread");
        }
        return threadPool;
    }
}
