package cn.callfans.mobile.server.impl.forest.client;

import cn.callfans.mobile.server.impl.forest.client.vo.DeviceVo;
import cn.callfans.mobile.server.impl.forest.C_ARM_3920_Client;
import cn.callfans.mobile.server.impl.forest.client.req.CARMLoginReq;
import cn.callfans.mobile.server.impl.forest.client.req.CARMRestartReq;
import cn.callfans.mobile.server.impl.forest.client.req.CARMStartOrStopReq;
import cn.callfans.mobile.server.impl.forest.rlt.CARMResp;
import cn.callfans.mobile.api.constants.RedisKeyConstants;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.framework.cache.RedisUtil;
import com.alibaba.fastjson.JSON;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;


/**
 * @描述：访问板卡机客户端
 * @創建人： Harman/Kardon
 * @創建時間：2025年03月28日 14:06
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Slf4j
@Component
public class Arm392000Client {

    @Resource
    private C_ARM_3920_Client c_arm_392000_client;

    @Resource
    private RedisUtil redisUtil;
    @Value("${mobile.c_arm_392000.phone:18818583435}")
    private String mobile;
    @Value("${mobile.c_arm_392000.mm:123456}")
    private String password;

    @Value("${cloud-future.port-value:11111}")
    private String portValue;

    @Value("${cloud-future.host:1111}")
    private String host;

    /**
     * 开关机重启
     * @param carmStartOrStopReq
     */
    public void optC_ARM_392000Device(CARMStartOrStopReq carmStartOrStopReq) {
        String sn = carmStartOrStopReq.getList().get(0).getBoardSn();
        log.info("板子 sn:{}",sn);
        String vid = carmStartOrStopReq.getList().get(0).getVid().toString();
        log.info("设备的 vid:{}",vid);
        String act = carmStartOrStopReq.getList().get(0).getAction();
        log.info("操作类型:{}",act);
        String boardIp = carmStartOrStopReq.getList().get(0).getBoardIp();
        log.info("板子 ip:{}",boardIp);
        String proxyUrl = "http://" + boardIp + "/vm/set?vid=" + vid + "&act=" + act;
        log.info("链接 proxyUrl:{}",proxyUrl);
        c_arm_392000_client.newStartOrStop(host, portValue, sn, proxyUrl, vid, act);
    }

    /**
     * 重启或重置
     */
    public void restartOrResetC_ARM_392000Device(CARMRestartReq carmRestartReq) {
        c_arm_392000_client.restartOrReset(carmRestartReq.getArmIp(), getLoginToken(carmRestartReq.getArmIp()), carmRestartReq);
    }

    /**
     * 设备信息
     */
    public List<DeviceVo> devices_Arm392000(String boardSn, String armIp) {
        List<DeviceVo> result = new ArrayList<>();
        CARMResp<CARMResp.DevicePage> devicePageCARMResp = c_arm_392000_client.pads_list(armIp, getLoginToken(armIp), boardSn);
        if (devicePageCARMResp != null && devicePageCARMResp.getResult_code() == 0) {
            List<CARMResp.DevicePage.Device> list = devicePageCARMResp.getResult_data().getList();
            list.forEach(device -> {
                DeviceVo vo = new DeviceVo();
                vo.setDeviceIp(device.getIp());
                vo.setIp(device.getBoard_ip());
                vo.setConIdx(device.getVid());
                vo.setNames(device.getPad_name());
                vo.setStatus(device.getState());
                vo.setDeviceMac(device.getMac());
                vo.setContainerId(device.getPad_sn());
                result.add(vo);
            });
        } else {
            log.error(JSON.toJSONString(devicePageCARMResp));
            redisUtil.del(RedisKeyConstants._arm392000);
        }
        return result;
    }

    /**
     * 获取 access_token
     * @return
     */
    private String getLoginToken(String armIp) {
        String token;
        if (redisUtil.hasKey(RedisKeyConstants._arm392000)) {
            token = checkToken(armIp, redisUtil.get(RedisKeyConstants._arm392000).toString());
        } else {
            token = refreshToken(armIp);
        }
        return token;
    }

    /**
     * 刷新token
     * @return 最新的token
     */
    private String refreshToken(String armIp) {
        if (redisUtil.hasKey(RedisKeyConstants._arm392000)) {
            redisUtil.del(RedisKeyConstants._arm392000);
        }
        String token = "";
        CARMResp<CARMResp.LoginInfo> login = c_arm_392000_client.login(armIp, CARMLoginReq.builder().phone(mobile).password(password).build());
        if (login != null && login.getResult_code() == 0) {
            CARMResp.LoginInfo resultData = login.getResult_data();
            token = resultData.getAccess_token();
            redisUtil.set(RedisKeyConstants._arm392000, token, 28000);
        } else {
            log.error(JSON.toJSONString(login));
            throw new BusinessException("获取392000板卡token失败,请排查日志信息");
        }
        return token;
    }

    private String checkToken(String armIp, String token) {
        String acc_token;
        try {
            c_arm_392000_client.checkToken(armIp, token);
            acc_token = token;
        } catch (Exception e) {
            log.error("token 失效：{}", e.getMessage());
            acc_token = refreshToken(armIp);
        }
        return acc_token;
    }
}
