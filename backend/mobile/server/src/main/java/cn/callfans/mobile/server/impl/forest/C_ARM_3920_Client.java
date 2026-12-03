package cn.callfans.mobile.server.impl.forest;

import cn.callfans.mobile.server.impl.forest.client.req.CARMLoginReq;
import cn.callfans.mobile.server.impl.forest.client.req.CARMRestartReq;
import cn.callfans.mobile.server.impl.forest.client.req.CARMStartOrStopReq;
import cn.callfans.mobile.server.impl.forest.rlt.CARMResp;
import cn.callfans.mobile.server.impl.forest.rlt.DeviceInfoResp;
import cn.callfans.mobile.server.impl.forest.rlt.NewCARMPadsListResp;
import cn.callfans.mobile.server.impl.forest.rlt.NewCARMResp;
import com.dtflys.forest.annotation.*;
import org.springframework.stereotype.Component;

/**
 * @描述：C_ARM_392000板卡信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年03月28日 13:42
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
//@BaseRequest(baseURL = "#{mobile.c_arm_392000.baseUrl}:#{mobile.c_arm_392000.port}" )
public interface C_ARM_3920_Client {

    /**
     * 未来云播登录
     *
     * @param loginReq
     */
    @Post(url = "/api/login")
    @Address(host = "{ip}", port = "7003")
    CARMResp<CARMResp.LoginInfo> login(@Var("ip") String ip, @JSONBody CARMLoginReq loginReq);

    /**
     * 检查token有效
     *
     * @param token
     * @return
     */
    @Get(url = "/api/loop/pads_list?page=1&size=0",
            headers = {
                    "Authorization: ${token}"
            })
    @Address(host = "{ip}", port = "7003")
    void checkToken(@Var("ip") String ip, @Var("token") String token);

    /**
     * 获取核心板上设备信息
     *
     * @param token
     * @param boardSn
     * @return
     */
    @Get(url = "/api/loop/pads_list?page=1&size=10&board_sn={boardSn}",
            headers = {
                    "Authorization: ${token}"
            })
    @Address(host = "{ip}", port = "7003")
    CARMResp<CARMResp.DevicePage> pads_list(@Var("ip") String ip, @Var("token") String token, @Var("boardSn") String boardSn);

    /**
     * 重启云机
     *
     * @param token
     * @param carmRestartReq
     * @return
     */
    @Put(url = "/api/pad/operate", headers = {"Authorization: ${token}"})
    @Address(host = "{ip}", port = "7003")
    CARMResp<Boolean> restartOrReset(@Var("ip") String ip, @Var("token") String token, @JSONBody CARMRestartReq carmRestartReq);

    /**
     * 批量启动或停止云机
     *
     * @param token
     * @param carmStartOrStopReq
     * @return
     */
    @Post(url = "/api/loop/change_pad_status", headers = {"Authorization: ${token}"})
    @Address(host = "{ip}", port = "7003")
    CARMResp<Object> startOrStop(@Var("ip") String ip, @Var("token") String token, @JSONBody CARMStartOrStopReq carmStartOrStopReq);


    /**
     * 新云机登录
     *
     * @param ip       设备ip
     * @param port     端口9002
     * @param loginReq 登录参数
     * @return 登录结果
     */
    @Post(url = "/loginBox")
    @Address(host = "{ip}", port = "{port}")
    NewCARMResp<Object> newLogin(@Var("ip") String ip, @Var("port") String port, @JSONBody CARMLoginReq loginReq);

    /**
     * 获取云机下设备列表
     *
     * @param ip 节点ip
     * @return 设备列表
     */
    @Get(url = "/vm/status", connectTimeout = 15000, readTimeout = 30000)
    @Address(host = "{ip}")
    NewCARMPadsListResp<Object> newPadsList(@Var("ip") String ip);

    /**
     * 检查token是否有效
     *
     * @param ip 设备ip
     * @return 结果
     */
    @Get(url = "/checkBoxToken")
    @Address(host = "{ip}", port = "{port}")
    NewCARMResp<Object> newCheckToken(@Var("ip") String ip, @Var("port") String port);


    /**
     * 新云机 开机、关机、重启
     *
     * @param ip       服务器ip
     * @param proxySn  板子sn
     * @param proxyUrl url
     * @param vid      设备所在节点序号
     * @param act      操作动作 开机、关机、重启
     * @return 结果
     */
    @Get(url = "/proxy?proxySn={proxySn}&proxyUrl={proxyUrl}")
    @Address(host = "{ip}", port = "{port}")
    NewCARMResp<Object> newStartOrStop(@Var("ip") String ip, @Var("port") String port, @Var("proxySn") String proxySn, @Var("proxyUrl") String proxyUrl, @Var("vid") String vid, @Var("act") String act);

    /**
     * 新云机新机
     *
     * @param ip      设备ip
     * @param port    端口9002
     * @param country 国家
     * @param model   手机品牌
     * @return 结果
     */
    @Get(url = "/newDeviceRandom?country={country}&model={model}", connectTimeout = 15000, readTimeout = 30000)
    @Address(host = "{ip}", port = "{port}")
    NewCARMResp<Object> newDeviceRandom(@Var("ip") String ip, @Var("port") String port, @Var("country") String country, @Var("model") String model);

    /**
     * 查询设备仿真信息 http://localhost:8888/proxy?proxySn=S2B32417E2B007C01&proxyUrl=http://172.25.1.21:18081/app/device/info
     */
    @Get(url = "/proxy?proxySn={proxySn}&proxyUrl={proxyUrl}")
    @Address(host = "{ip}", port = "{port}")
    DeviceInfoResp<Object> newDeviceInfo(@Var("ip") String ip, @Var("port") String port, @Var("proxySn") String proxySn, @Var("proxyUrl") String proxyUrl);
}
