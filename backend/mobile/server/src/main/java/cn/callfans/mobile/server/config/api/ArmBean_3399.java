package cn.callfans.mobile.server.config.api;

import cn.callfans.mobile.server.impl.forest.client.DeviceClient;
import cn.callfans.mobile.server.impl.forest.client.NodeClient;
import cn.callfans.mobile.server.impl.forest.client.param.DeviceRestartParam;
import cn.callfans.mobile.server.impl.forest.client.param.NodeJobParam;
import cn.callfans.mobile.server.impl.forest.cmdexec.remote.ExecRemote;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.enums.OperateEnum_ARM;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import com.alibaba.fastjson.JSON;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;
import lombok.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

import static cn.callfans.mobile.server.impl.forest.client.ContainerClient.COMMAND_CONTAINER_REBOOT;
import static cn.callfans.mobile.server.impl.forest.client.ContainerClient.COMMAND_CONTAINER_STOP;

@Builder
@Data
@AllArgsConstructor
@NoArgsConstructor(force = true)
@EqualsAndHashCode(callSuper = true)
public class ArmBean_3399 extends ArmBean {

    private static final Logger logger = LoggerFactory.getLogger(ArmBean_3399.class);

    private final Long armId;

    private final String armIp;

    private List<String> nodeIps;

    private final List<ArmNodes> nodes = new ArrayList<>();


    public ArmBean_3399(Long armId, String armIp, String nodeUser, String nodePass) {
        super.ping = conn(armIp);
        super.nodeUser = nodeUser;
        super.nodePass = nodePass;
        this.armId = armId;
        this.armIp = armIp;
    }

    @Override
    public List<ArmNodes> getNodes() {
        if (super.ping && !this.nodeIps.isEmpty()) {
            for (int i = 0; i < this.nodeIps.size(); i++) {
                ArmNodes node = new ArmNodes();
                node.setNodeCode(i+1);
                node.setNodeName("No.".concat(String.valueOf(i+1)));
                node.setNodeAddress(nodeIps.get(i));
                node.setArmId(this.armId);
                node.setNodeState(DeviceStateEnum.ONLINE);
                node.setNodeConnIp(node.getNodeAddress(), Boolean.TRUE);
                this.nodes.add(node);
            }
            List<Future<?>> futures = new ArrayList<>();
            this.nodes.forEach(node -> {
                if (DeviceStateEnum.OFFLINE.equals(node.getNodeState())) {
                    return;
                }
                Future<?> submit = getThreadPool().submitListenable(() -> {
                    try {
                        node.setImageNum(new DeviceClient().countNum(node.getNodeAddress(), super.nodeUser, super.nodePass));
                    } catch (JSchException | IOException e) {
                        logger.error("获取节点[{}]下设备数量失败", node.getNodeAddress());
                    }
                });
                futures.add(submit);
            });
            try {
                for (Future<?> future : futures) {
                    future.get();
                }
            } catch (InterruptedException | ExecutionException e) {
                throw new RuntimeException(e);
            }
//            threadPool.shutdown();
        }

        return this.nodes;
    }

    @Override
    public void makeNodeIps() {
        //  2.根据3399节点规律本地生成节点ip后链接 x.x.10.1-96 ，而节点ip网段必须比和bmc在同一网段下
        List<String> nodeIps = new ArrayList<>();
        if (conn(armIp)) {
            String[] split = armIp.split("\\.", 3);
            String startIpHead = split[0].concat(".").concat(split[1]).concat(".");
            for (int i = 1; i < 97; i++) {
                String ip = startIpHead.concat("110.").concat(String.valueOf(i));
                if (!conn(ip)) continue;
                nodeIps.add(ip);
            }
        }
        this.nodeIps = nodeIps;
    }

    @Override
    public void pushScript(NodeJobParam param) throws JSchException, SftpException, IOException {
        if (!super.conn(param.getNodeIp()) || !super.conn(param.getTargetIp())) return;
        NodeClient.pushScriptJob_3399(param.getNodeIp(), param.getNodeUser(), param.getNodePasd(), "init_3399_websocket.sh",
                "websocket_start.py");
    }

    @Override
    public Boolean restartMapping(NodeJobParam param) throws JSchException, IOException {
        logger.info("开始重启设备{}", JSON.toJSONString(param));
        if (!super.conn(param.getNodeIp()) || !super.conn(param.getTargetIp())){
            logger.error("[{}]或[{}]网络不通，请检查", param.getNodeIp(), param.getTargetIp());
            return Boolean.FALSE;
        }
        return NodeClient.portWebSocketMapping_3399(param.getScriptName(), param.getNodeIp(), param.getNodeUser(), param.getNodePasd(),param.getLocalPort(), param.getTargetIp());
    }
    @Override
    public Boolean restartOrStartOrStopNode(OperateEnum_ARM operation, String nodeCodes) {
        // TODO 3399 带接入
        throw new BusinessException(I18nUtils.getMessage("exception.arm.3399.node.type.not.supported"));
    }

    @Override
    public void updatePhoneRunningState(DeviceRestartParam param) {
        NodeJobParam dto = param.getDockerReq();
        ExecRemote execRemote = new ExecRemote(dto.getNodeIp(), dto.getNodeUser(), dto.getNodePasd(), false);
        switch (param.getOperation()) {
            case POWER_ON, RESTART -> {
                try {
                    execRemote.exec(COMMAND_CONTAINER_REBOOT + dto.getDeviceCode());
                } catch (JSchException | IOException e) {
                    throw new BusinessException(e.getMessage());
                }
            }
            case SHUTDOWN -> {
                try {
                    execRemote.exec(COMMAND_CONTAINER_STOP + dto.getDeviceCode());
                } catch (JSchException | IOException e) {
                    throw new BusinessException(e.getMessage());
                }
            }
            default -> throw new BusinessException(I18nUtils.getMessage("exception.arm.bmc.node.operation.not.supported"));
        }
    }
}
