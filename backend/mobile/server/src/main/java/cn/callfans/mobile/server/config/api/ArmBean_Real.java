package cn.callfans.mobile.server.config.api;

import cn.callfans.mobile.server.impl.forest.client.NodeClient;
import cn.callfans.mobile.server.impl.forest.client.param.DeviceRestartParam;
import cn.callfans.mobile.server.impl.forest.client.param.NodeJobParam;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.enums.OperateEnum_ARM;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * @描述：实体机
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月23日 15:46
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Builder
@Data
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class ArmBean_Real extends ArmBean {

    /**
     * 真机IP地址
     */
    private String realDeviceIp;

    private final Long armId;

    private List<ArmNodes> ips = new ArrayList<>();

    @Override
    public List<ArmNodes> getNodes() {
        return this.ips;
    }

    @Override
    public void makeNodeIps() {
        if (!super.conn(this.realDeviceIp)) {
            throw new BusinessException(I18nUtils.getMessage("exception.arm.real.device.ip.invalid"));
        }
        ips.add(ArmNodes.builder().nodeAddress(this.realDeviceIp).armId(armId).nodeState(conn(realDeviceIp)? DeviceStateEnum.ONLINE: DeviceStateEnum.OFFLINE).build());
    }

    @Override
    public void pushScript(NodeJobParam param) throws JSchException, SftpException, IOException {
        if (!super.conn(param.getNodeIp()) || !super.conn(param.getTargetIp())) return;
        NodeClient.pushScriptJob_3399(param.getNodeIp(), param.getNodeUser(), param.getNodePasd(), "init_3399_websocket.sh",
                "websocket_start.py");
    }

    @Override
    public Boolean restartMapping(NodeJobParam param) throws JSchException, IOException {
        if (!super.conn(param.getNodeIp()) || !super.conn(param.getTargetIp())) return Boolean.FALSE;
        return NodeClient.portWebSocketMapping_Real(param);
    }

    @Override
    public Boolean restartOrStartOrStopNode(OperateEnum_ARM operation, String nodeCodes) {
        throw new BusinessException(I18nUtils.getMessage("exception.arm.real.node.operation.not.supported"));
    }

    @Override
    public void updatePhoneRunningState(DeviceRestartParam param) {

    }
}
