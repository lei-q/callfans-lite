package cn.callfans.mobile.server.impl.forest.client.param;

import cn.callfans.commons.enums.ArmChipEnum;
/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月26日 10:46
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class RealMobileJobParam extends NodeJobParam {

    RealMobileJobParam(String nodeIp, String nodeUser, String nodePasd, String scriptName, String localPort, String targetIp, ArmChipEnum armChip, Integer loopNum, String deviceCode) {
        super(nodeIp, nodeUser, nodePasd, scriptName, localPort, targetIp, armChip, loopNum, deviceCode);
    }
}
