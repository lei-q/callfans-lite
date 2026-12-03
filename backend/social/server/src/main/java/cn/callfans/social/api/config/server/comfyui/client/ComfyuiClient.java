package cn.callfans.social.api.config.server.comfyui.client;


import cn.callfans.social.api.config.api.comfyui.client.rlt.PromptRlt;
import cn.callfans.social.api.config.api.comfyui.client.rlt.QueueRlt;
import cn.callfans.social.api.config.api.comfyui.dto.CleanQueue;
import cn.callfans.social.api.config.api.comfyui.dto.ImageInfo;
import cn.callfans.social.api.config.api.comfyui.dto.PromptBody;
import cn.callfans.social.api.config.api.comfyui.dto.PromptHistory;
import com.dtflys.forest.annotation.*;

@BaseRequest(baseURL = "#{comfy.rest}")
public interface ComfyuiClient {

    /**
     * 触发绘图
     * @param promptBody
     * @return
     */
    @Post(url = "/api/prompt")
    PromptRlt prompt(@JSONBody PromptBody promptBody) throws Exception;

    /**
     * 图片预览
     * @param imageInfo
     * @return
     */
    @Get("/view")
    String view(@Query ImageInfo imageInfo);

    /**
     * 历史详情
     * @param promptId
     * @return
     */
    @Get("/history/{promptId}")
    PromptHistory history(@Var("promptId") String promptId) throws Exception;

    /**
     * 获取队列
     */
    @Get("/queue")
    QueueRlt getQueue();

    /**
     * 清空队列
     * @param cleanQueue
     */
    @Post("/queue")
    void clearQueue(@JSONBody CleanQueue cleanQueue);

    /**
     * 取消当前工作流
     */
    @Post("/interrupt")
    void interrupt();
}
