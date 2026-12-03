package cn.callfans.social.api.config.server.comfyui.client;

import cn.callfans.social.api.config.api.comfyui.client.runninghub.req.HubDefaultParam;
import cn.callfans.social.api.config.api.comfyui.client.runninghub.req.HubTaskParam;
import cn.callfans.social.api.config.api.comfyui.client.runninghub.rlt.HubBaseResponse;
import com.dtflys.forest.annotation.*;

import java.io.File;

/**
 * @描述：RunningHub 客户端
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月19日 16:38
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@BaseRequest(baseURL = "#{callfans.runninghub.rest}")
public interface RunningHubClient {
    /**
     * 该方式运行 workflow，相当于在不改变原有workflow的任何参数的情况下，直接点了一下"运行"按钮。
     */
    @Post(url = "/task/openapi/create", readTimeout = 25000)
    HubBaseResponse create(@JSONBody HubTaskParam param);

    /**
     * 在AI应用详情页中可查看示例nodeInfoList
     */
    @Post(url = "/task/openapi/ai-app/run")
    HubBaseResponse run();

    /**
     * 查询任务状态
     */
    @Post(url = "/task/openapi/status")
    HubBaseResponse status(@JSONBody HubDefaultParam param);

    /**
     * 查询任务生成结果
     */
    @Post(url = "/task/openapi/outputs")
    HubBaseResponse outputs(@JSONBody HubDefaultParam param);

    /**
     * 取消ComfyUI任务
     */
    @Post(url = "/task/openapi/cancel")
    HubBaseResponse cancel(@JSONBody HubDefaultParam param);

    /**
     * 获取账户信息
     */
    @Post(url = "/uc/openapi/accountStatus")
    HubBaseResponse accountStatus(@JSONBody HubDefaultParam param);

    /**
     * 上传资源（图片、视频、音频）
     */
    @Post(url = "/task/openapi/upload",
        headers = {
            "Content-Type:multipart/form-data"
        },
        connectTimeout = 25000,
        readTimeout = 25000
    )
    HubBaseResponse upload(@Body("apiKey") String apiKey, @DataFile("file") File file, @Body("fileType") String fileType);


}
