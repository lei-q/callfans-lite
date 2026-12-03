package cn.callfans.mobile.server.config.api;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.enums.OperateEnum_ARM;
import cn.callfans.mobile.server.impl.forest.A_ARM_3588_BMCClient;
import cn.callfans.mobile.server.impl.forest.client.DeviceClient;
import cn.callfans.mobile.server.impl.forest.client.NodeClient;
import cn.callfans.mobile.server.impl.forest.client.param.DeviceRestartParam;
import cn.callfans.mobile.server.impl.forest.client.param.NodeJobParam;
import cn.callfans.mobile.server.impl.forest.cmdexec.remote.ExecRemote;
import cn.hutool.extra.spring.SpringUtil;
import com.dtflys.forest.http.ForestResponse;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;
import lombok.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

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
public class ArmBean_3588 extends ArmBean {

    private static final Logger logger = LoggerFactory.getLogger(ArmBean_3588.class);

    private final A_ARM_3588_BMCClient a_arm_3588_bmcClient;

    private final String bmcPort;

    private final Long armId;

    private final String armIp;

    private ArmChipEnum chip = ArmChipEnum.ARM_3588;

    private final List<ArmNodes> nodes = new ArrayList<>();

    public ArmBean_3588(Long armId, String armIp, String bmcPort, String nodeUser, String nodePass) {
        super.ping = conn(armIp);
        super.nodeUser = nodeUser;
        super.nodePass = nodePass;
        this.armId = armId;
        this.armIp = armIp;
        this.bmcPort = bmcPort;
        this.a_arm_3588_bmcClient = SpringUtil.getBean(A_ARM_3588_BMCClient.class);
    }

    @Override
    public List<ArmNodes> getNodes() {
        return this.nodes;
    }


    @Override
    public void makeNodeIps() {
        if (!super.ping) throw new BusinessException("服务器无法连接");
        ForestResponse<String> nodeInfo = a_arm_3588_bmcClient.getNodeInfo(armIp, bmcPort);
        if (nodeInfo.isError()) {
            logger.error("该服务器地址：[{}],存在某种问题，请排查该服务器", armIp);
            return;
        }
        String result = nodeInfo.getResult();
        if (!StringUtils.isEmpty(result)) {
            String[] nodes = result.split("node");
            for (int i = 0; i < nodes.length; i++) {
                if (StringUtils.isEmpty(nodes[i]) || !nodes[i].contains("[")) continue;
                ArmNodes armNode = this.get3588ArmNodes(armId, i, nodes);
                this.nodes.add(armNode);
            }
        }
        List<Future<?>> futures = new ArrayList<>();
        this.nodes.forEach(node -> {
            if (DeviceStateEnum.OFFLINE.equals(node.getNodeState())) return;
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
        logger.info("根据ARM服务器地址获取节点信息结束，节点数量：[{}]", this.nodes.size());
    }

    @Override
    public void pushScript(NodeJobParam param) throws JSchException, SftpException, IOException {
        if (!super.conn(param.getNodeIp()) || !super.conn(param.getTargetIp())) return;
        NodeClient.pushScriptJob_3588(param);
    }

    @Override
    public Boolean restartMapping(NodeJobParam param) throws JSchException, IOException {
        logger.info("开始重启设备{}", param.getTargetIp());
        if (!super.conn(param.getNodeIp()) || !super.conn(param.getTargetIp())){
            logger.error("[{}]或[{}]网络不通，请检查", param.getNodeIp(), param.getTargetIp());
            return Boolean.FALSE;
        }
        return NodeClient.portWebSocketMapping_3588(param);
    }


    @Override
    public Boolean restartOrStartOrStopNode(OperateEnum_ARM operation, String nodeCodes) {
        return a_arm_3588_bmcClient.restartNode(this.armIp, String.format(operation.getInstruct(), nodeCodes)).getResult();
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

    /**
     * 根据ARM及下标获取设备节点信息
     * @param armId arm服务器ID
     * @param i 下标
     * @param nodes 节点集合
     * @return 节点信息
     */
    private ArmNodes get3588ArmNodes(Long armId, int i, String[] nodes) {
        ArmNodes armNode = new ArmNodes();
        armNode.setNodeName("No.".concat(String.valueOf(i)));
        armNode.setImageNum(0);
        armNode.setArmId(armId);
        String nodeCode = nodes[i].split(":")[0];
        armNode.setNodeCode(Integer.parseInt(nodeCode.substring(1, nodeCode.length() - 1)) + 1);
        if ("on".equals(nodes[i].split("status: ")[1].split("\n")[0])) {
            armNode.setNodeState(DeviceStateEnum.ONLINE);
            if (nodes[i].contains("ether")) {
                armNode.setNodeMac(nodes[i].split("ether ")[1].split(" ")[0]);
            }
//            armNode.setGateway(nodes[i].split("broadcast ")[1].split("\n")[0].replace("255.255", "0.1"));
            if (nodes[i].contains("inet ")) {
                armNode.setNodeAddress(nodes[i].split("inet ")[1].split(" ")[0]);
                armNode.setNodeConnIp(armNode.getNodeAddress(), Boolean.TRUE);
            }
            if (nodes[i].contains("inet6")) {
                armNode.setNodeAddressIpv6(nodes[i].split("inet6 ")[1].split(" ")[0]);
            }
        } else {
            armNode.setNodeState(DeviceStateEnum.OFFLINE);
            armNode.setNodeAddress(this.armIp.substring(0, this.armIp.lastIndexOf(".") + 1).concat(String.valueOf(i)));
        }
        return armNode;
    }
}
