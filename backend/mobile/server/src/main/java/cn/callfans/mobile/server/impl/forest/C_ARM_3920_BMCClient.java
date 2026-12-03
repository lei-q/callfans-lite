package cn.callfans.mobile.server.impl.forest;

import cn.callfans.mobile.server.impl.forest.rlt.CARMBMCResp;
import com.dtflys.forest.annotation.*;
import org.springframework.stereotype.Component;

/**
 * @描述：C_ARM_392000BMC上板卡信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年03月28日 13:42
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
//@BaseRequest(baseURL = "#{mobile.c_arm_392000.baseUrl}" )
public interface C_ARM_3920_BMCClient {

    /**
     * 获取全部节点信息
     *
     * @return
     */
    @Get(url = "/bmc/board/list?pageNo=0&pageSize=100",
            headers = {
                    "cookie: ${cookie}"
            })
    @Address(host = "{ip}")
    CARMBMCResp<CARMBMCResp.C_Arm_NodePage> getCARMBMCNode(@Var("ip") String ip, @Var("cookie") String cookie);

    /**
     * 重启节点
     * @param cookie
     * @param slot
     * @return
     */
    @Post(url = "/bmc/board/batch/restart?slot=${slot}")
    @Address(host = "{ip}")
    CARMBMCResp<?> restartCARMBMCNode(@Var("ip") String ip, @Var("cookie") String cookie, @Var("slot") String slot);
}