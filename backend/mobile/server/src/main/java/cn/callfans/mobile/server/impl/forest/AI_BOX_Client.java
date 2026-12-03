package cn.callfans.mobile.server.impl.forest;

import cn.callfans.mobile.server.impl.forest.client.req.AIBOXOperation;
import cn.callfans.mobile.server.impl.forest.rlt.AIBoxResp;
import cn.callfans.mobile.server.impl.forest.rlt.AIBoxRestartOrResetResp;
import com.dtflys.forest.annotation.*;
import org.springframework.stereotype.Component;

/**
 * @描述：百度盒子信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月9日 13:47
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component(value = "aI_BOX_Client")
//@BaseRequest(baseURL = "#{mobile.aibox.baseUrl}:#{mobile.aibox.port}" )
public interface AI_BOX_Client {


    /**
     * 获取容器
     *
     * @param operation
     */
    @Post(url = "/containers")
    @Address(host = "{ip}", port = "11223")
    AIBoxResp list(@Var("ip") String ip, @JSONBody AIBOXOperation operation);

    /**
     * 创建容器
     *
     * @param operation
     */
    @Post(url = "/containers")
    @Address(host = "{ip}", port = "11223")
    AIBoxResp create(@Var("ip") String ip, @JSONBody AIBOXOperation operation);

    /**
     * 停止容器（同步等待响应，调用方应根据 {@link AIBoxResp#isSuccess()} 判定是否成功）。
     * <p>约束：{@link AIBOXOperation#getVmSN()} <b>必传</b>，{@link AIBOXOperation#getPhoneSN()} 应为空
     * ——关机操作仅依据 vmSN 路由。
     *
     * @param operation
     */
    @Post(url = "/containers", connectTimeout = 10000, readTimeout = 30000)
    @Address(host = "{ip}", port = "11223")
    AIBoxResp stop(@Var("ip") String ip, @JSONBody AIBOXOperation operation);

    /**
     * 启动容器（同步等待响应，调用方应根据 {@link AIBoxResp#isSuccess()} 判定是否成功）。
     * <p>约束：{@link AIBOXOperation#getPhoneSN()} 与 {@link AIBOXOperation#getVmSN()} <b>均必传</b>
     * ——开机操作需要两者协同定位槽位。
     * <p>readTimeout 120s：容器冷启动普遍超过 10s，过短的读超时会令"盒子正常执行中"
     * 被客户端误判为失败（2026-10-29 事故根因之一）。
     *
     * @param operation
     */
    @Post(url = "/containers", connectTimeout = 10000, readTimeout = 120000)
    @Address(host = "{ip}", port = "11223")
    AIBoxResp start(@Var("ip") String ip, @JSONBody AIBOXOperation operation);

    /**
     * 重启云机。
     * <p>约束：{@link AIBOXOperation#getVmSN()} <b>必传</b>，{@link AIBOXOperation#getPhoneSN()} 应为空
     * ——重启操作仅依据 vmSN 路由。
     *
     * @param operation
     * @return
     */
    @Post(url = "/containers")
    @Address(host = "{ip}", port = "11223")
    AIBoxRestartOrResetResp restart(@Var("ip") String ip, @JSONBody AIBOXOperation operation);

    /**
     * 重置云机
     * <p>readTimeout 120s：双清（data+image）在盒子上耗时较长，默认读超时会把它误判成失败，
     * 导致调用方跳过清理动作。
     *
     * @param operation
     * @return
     */
    @Post(url = "/containers", connectTimeout = 10000, readTimeout = 120000)
    @Address(host = "{ip}", port = "11223")
    AIBoxRestartOrResetResp reset(@Var("ip") String ip, @JSONBody AIBOXOperation operation);
}
