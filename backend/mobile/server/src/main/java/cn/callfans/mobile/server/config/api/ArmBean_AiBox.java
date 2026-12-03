package cn.callfans.mobile.server.config.api;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.enums.OperateEnum_ARM;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.mobile.server.impl.forest.AI_BOX_Client;
import cn.callfans.mobile.server.impl.forest.client.AiBoxL02Client;
import cn.callfans.mobile.server.impl.forest.client.ArmServerClient;
import cn.callfans.mobile.server.impl.forest.client.param.DeviceRestartParam;
import cn.callfans.mobile.server.impl.forest.client.param.NodeJobParam;
import cn.callfans.mobile.server.impl.forest.client.req.AIBOXOperation;
import cn.hutool.extra.spring.SpringUtil;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;
import lombok.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * @描述：百度盒子
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月09日 15:52
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Builder
@Data
@AllArgsConstructor
@NoArgsConstructor(force = true)
@EqualsAndHashCode(callSuper = true)
public class ArmBean_AiBox extends ArmBean {

    private static final Logger log = LoggerFactory.getLogger(ArmBean_AiBox.class);

    private final Long armId;

    private String armIp;

    private List<ArmNodes> nodes = new ArrayList<>();

    private AiBoxL02Client aiBoxL02Client;

    private AI_BOX_Client ai_box_client;

    private ArmChipEnum chip = ArmChipEnum.AIBOX_L02;

    private IArmNodesService armNodesService;

    public ArmBean_AiBox(Long armId, String armIp) {
        this.armId = armId;
        this.armIp = armIp;
        this.aiBoxL02Client = SpringUtil.getBean("aiBoxL02Client");
        this.ai_box_client = SpringUtil.getBean("aI_BOX_Client");
        this.armNodesService = SpringUtil.getBean(IArmNodesService.class);
        this.makeNodeIps();
    }

    @Override
    public List<ArmNodes> getNodes() {
        return this.nodes;
    }

    @Override
    public void makeNodeIps() {
        // 百度盒子暂无节点,先使用本身的armIp作为承载
        ArmNodes armNodes = new ArmNodes();
        armNodes.setArmId(this.armId);
        armNodes.setNodeAddress(armIp);
        armNodes.setNodeCode(this.armNodesService.getNextAvailableNodeCode());
        armNodes.setNodeState(DeviceStateEnum.ONLINE);
        try {
            armNodes.setNodeConnIp(InetAddress.getLocalHost().getHostAddress());
            armNodes.setNodeMac(ArmServerClient.getMac("linaro", "linaro", armIp, chip));
        } catch (IOException e) {
            log.error("获取本机IP地址失败， e:[{}]", e.getMessage());
        }
        this.nodes= List.of(armNodes);
    }

    @Override
    public void pushScript(NodeJobParam param) throws JSchException, SftpException, IOException {

    }

    @Override
    public Boolean restartMapping(NodeJobParam param) throws JSchException, IOException {
        return null;
    }

    @Override
    public Boolean restartOrStartOrStopNode(OperateEnum_ARM operation, String nodeCodes) {
        return null;
    }

    @Override
    public void updatePhoneRunningState(DeviceRestartParam param) {
        AIBOXOperation aiboxOperation = param.getAiboxOperation();
        // 上游 {@link MobileDeviceServiceImpl#resolveAiboxOperation} 已经按 AIBOX_L02 分流规则
        // （POWER_ON: phoneSN+vmSN; RESTART/SHUTDOWN: 仅 vmSN）填好 aiboxOperation，
        // 本处只做透传到 {@link AI_BOX_Client} 的 start/stop/restart。
        // 任何对 vmSN/phoneSN 的约束校验集中于上游，避免在此处重复实现。
//        aiBoxL02Client.optAI_BOXDevice(aiboxOperation, param.getDockerReq().getNodeIp());
        switch (param.getOperation()) {
            case SHUTDOWN -> ai_box_client.stop(param.getDockerReq().getNodeIp(), aiboxOperation);
            case POWER_ON -> ai_box_client.start(param.getDockerReq().getNodeIp(), aiboxOperation);
            case RESTART -> ai_box_client.restart(param.getDockerReq().getNodeIp(), aiboxOperation);
        }
    }

    @Override
    public boolean conn(String armIp) {
        return super.conn(armIp);
    }

    @Override
    public ThreadPoolTaskExecutor getThreadPool() {
        return super.getThreadPool();
    }
}
