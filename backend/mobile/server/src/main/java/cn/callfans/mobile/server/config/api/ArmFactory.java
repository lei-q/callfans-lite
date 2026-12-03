package cn.callfans.mobile.server.config.api;

import cn.hutool.extra.spring.SpringUtil;
import cn.callfans.mobile.server.impl.forest.A_ARM_3588_BMCClient;
import cn.callfans.commons.enums.ArmChipEnum;

public class ArmFactory {

    private final ArmBean armBean;

    public ArmFactory(ArmBean bean) {
        this.armBean = bean;
        this.armBean.makeNodeIps();
    }

    /**
     * 获取arm服务
     * @param chip 芯片类型
     * @param ip 服务器地址
     * @param armId 服务器编号
     * @return
     */
    public static ArmBean getBean(ArmChipEnum chip, String ip, Long armId) {
        return switch (chip) {
            case ARM_3399 -> ArmBean_3399.builder().armIp(ip).armId(armId).build();
            case ARM_3588 ->
                    ArmBean_3588.builder().armId(armId).armIp(ip).bmcPort("80").a_arm_3588_bmcClient(SpringUtil.getBean(A_ARM_3588_BMCClient.class)).build();
            case REAL_MOBILE -> ArmBean_Real.builder().realDeviceIp(ip).build();
            case C_ARM_392000 -> C_ARM_BMC392000.builder().armId(armId).armIp(ip).build();
            case AIBOX_L02 -> new ArmBean_AiBox(armId, ip);
            default -> throw new RuntimeException("error arm type");
        };
    }

    public ArmBean getObject() {
        return this.armBean;
    }

}
