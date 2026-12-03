package cn.callfans.mobile.server.config.api;

import cn.callfans.mobile.server.impl.forest.client.Arm392000Client;
import cn.callfans.mobile.server.impl.forest.client.param.DeviceRestartParam;
import cn.callfans.mobile.server.impl.forest.client.param.NodeJobParam;
import cn.callfans.mobile.server.impl.forest.C_ARM_3920_BMCClient;
import cn.callfans.mobile.server.impl.forest.rlt.CARMBMCResp;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.enums.OperateEnum_ARM;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import cn.hutool.core.net.NetUtil;
import cn.hutool.extra.spring.SpringUtil;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;
import lombok.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * @描述：板卡机器
 * @創建人： Harman/Kardon
 * @創建時間：2025年03月28日 10:29
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Builder
@Data
@AllArgsConstructor
@NoArgsConstructor(force = true)
@EqualsAndHashCode(callSuper = true)
public class C_ARM_BMC392000 extends ArmBean {

    private final Long armId;

    private String armIp;

    private List<ArmNodes> nodes = new ArrayList<>();

    private C_ARM_3920_BMCClient client;

    private Arm392000Client c_arm_392000Client;

    private String cookie;

    public C_ARM_BMC392000(Long armId, String armIp) {
        super.ping = conn(armIp);
        this.armId = armId;
        this.armIp = armIp;
        this.client = SpringUtil.getBean(C_ARM_3920_BMCClient.class);
        this.cookie = SpringUtil.getProperty("mobile.c_arm_392000.bmc_cookie");
        this.c_arm_392000Client = SpringUtil.getBean(Arm392000Client.class);
        this.makeNodeIps();
    }

    @Override
    public List<ArmNodes> getNodes() {
        return this.nodes;
    }

    @Override
    public void makeNodeIps() {
        if (!super.ping) throw new BusinessException(I18nUtils.getMessage("exception.arm.bmc.server.unreachable"));
        CARMBMCResp<CARMBMCResp.C_Arm_NodePage> carmbmcNode = client.getCARMBMCNode(this.armIp, cookie);
        if (carmbmcNode.getCode() != 0) {
            throw new BusinessException(I18nUtils.getMessage("exception.arm.bmc.get.node.failed", carmbmcNode.getMsg()));
        }
        CARMBMCResp.C_Arm_NodePage data = carmbmcNode.getData();
        data.getList().forEach(node -> {
            this.nodes.add(ArmNodes.builder().armId(this.armId)
                    .nodeAddress(node.getIp())
                    .gateway(node.getGateway())
                    .nodeMac(node.getMac())
                    .nodeName("No." + node.getSlot() + 1)
                    .boardSn(node.getSn())
                    .nodeCode(node.getSlot()) // slot
                    .nodeState(node.getOsRunning() ? DeviceStateEnum.ONLINE : DeviceStateEnum.OFFLINE)
                    .systemName(node.getCpuModel()).systemVersion(node.getOsVersion())
                            .nodeConnIp(NetUtil.getLocalhost().getHostAddress())
                    .build());
        });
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
        switch (operation) {
            case POWER_ON , RESTART-> {
                CARMBMCResp<?> carmbmcResp = client.restartCARMBMCNode(this.armIp, this.cookie, nodeCodes);
                return carmbmcResp.getCode() == 200;
            }
//            case SHUTDOWN -> {
//                throw new BusinessException("暂不支持");
//            }
            default -> { throw new BusinessException(I18nUtils.getMessage("exception.arm.bmc.node.operation.not.supported"));}
        }
    }

    @Override
    public void updatePhoneRunningState(DeviceRestartParam param) {
        if (null == this.c_arm_392000Client) this.c_arm_392000Client = SpringUtil.getBean(Arm392000Client.class);
        switch (param.getAiboxOperation().opTypeEnum()) {
            case START, STOP, RESTART -> {
                c_arm_392000Client.optC_ARM_392000Device(param.getCarmStartOrStopReq());
            }
//            case restart -> {
//                c_arm_392000Client.restartOrResetC_ARM_392000Device(param.getCarmRestartReq());
//            }
            default -> throw new BusinessException(I18nUtils.getMessage("exception.arm.bmc.node.operation.not.supported"));
        }
    }
}
