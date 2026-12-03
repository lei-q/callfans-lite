package cn.callfans.social.api.config.server.comfyui.websocket.event;

import cn.callfans.social.api.config.server.comfyui.client.ComfyuiClient;
import cn.callfans.social.api.config.api.comfyui.dto.PromptBody;
import cn.callfans.social.api.config.api.comfyui.dto.PromptHistory;
import cn.callfans.social.api.config.server.comfyui.mq.envet.ComfyuiStartEvent;
import cn.callfans.social.api.config.server.comfyui.websocket.anno.Path;
import cn.callfans.social.api.config.server.comfyui.websocket.event.param.EventParam;
import cn.callfans.social.api.config.api.comfyui.workflow.WorkflowInvoker;
import cn.callfans.social.api.config.api.enums.ComfyuiTask;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.spring.SpringUtil;
import cn.hutool.json.JSON;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static cn.callfans.social.api.config.api.enums.ComfyuiTask.TITLE_HASHTAGS_MAIN;
import static cn.hutool.json.JSONUtil.parse;

/**
 * @描述：自定义社交媒体文案生成
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月12日 16:35
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Path("/customSM")
@Slf4j
public class CustomizedSocialGeneration extends AbstractEvent implements WorkflowInvoker {

    private String titleRef;

    private String mainTextRef;

    public CustomizedSocialGeneration(String titleRef, String mainTextRef, String topic, ComfyuiTask comfyuiTask, String taskRef,
                                      String minioAddress, boolean keepRunning) {
        this.titleRef = titleRef;
        this.mainTextRef = mainTextRef;
        this.topic = topic;
        this.comfyuiTask = comfyuiTask;
        super.taskRef = taskRef;
        super.minioAddress = minioAddress;
        super.keepRunning = keepRunning;
    }

    @Override
    public String comfyScript() {
        return readFileFromClasspath("script/customized_social_media_create.json");
    }

    @Override
    public String extra() {
        return readFileFromClasspath("script/customized_social_media_create.json");
    }

    @Override
    public Map<String, String> getResult() {
        if (null == this.callbackResult) return new HashMap<>();
        List o = this.callbackResult.get("138", JSONObject.class).get("text", List.class);
        Map<String, String> map = new HashMap<>();
        if (null != (o) &&!o.isEmpty()) {
            map.put("keyWords", String.valueOf(o.get(0)));
            this.titleRef = String.valueOf(o.get(0));
        }
        List o1 = this.callbackResult.get("212", JSONObject.class).get("text", List.class);
        if (null != (o1) && !o1.isEmpty()) {
            map.put("coverText", String.valueOf(o1.get(0)));
        }
      return map;
    }

    @Override
    public JSONObject callback(JSONObject finished) {
        finished.putOpt("type", "finished");
        finished.set("clientId", clientId);
        String promptId = finished.getByPath("data.prompt_id", String.class);
        ComfyuiClient comfyuiClient = SpringUtil.getBean(ComfyuiClient.class);
        PromptHistory history = null;
        try {
            history = comfyuiClient.history(promptId);
        } catch (Exception e) {
            log.error("调用aigc历史记录失败，稍后重试");
        }
        if (Objects.isNull(history) || history.isEmpty()) {
            return JSONUtil.parseObj("{}");
        }
        JSONObject structure = JSONUtil.parseObj(history.get(promptId));
        JSONObject status = structure.get("status", JSONObject.class);
        if (null != status) {
            this.isError = !status.get("completed", Boolean.class)
                    && "error".equals(status.get("status_str", String.class));
        }
        this.callbackResult = JSONUtil.parseObj(structure.get("outputs"));
        return JSONUtil.parseObj(structure.get("outputs"));
    }

    @Override
    public boolean hasNext() {
        return StrUtil.isNotBlank(this.topic);
    }

    public ComfyuiTask getNext() {
        return TITLE_HASHTAGS_MAIN;
    }

    @Override
    public Boolean isError() {
        return this.isError;
    }

    @Override
    public void doNext() {
        if (super.isKeepRunning() && StrUtil.isNotBlank(this.topic)) {
            PromptBody promptBody = new PromptBody();
            promptBody.setClient_id(this.clientId);
            promptBody.setApi("template");
            AbstractEvent textEvent = getEvent(EventParam.builder().comfyuiTask(TITLE_HASHTAGS_MAIN)
                    .taskRef(super.taskRef).keepRunning(super.keepRunning)
                    .minIoAddress(super.minioAddress).build());;
            String apiScript = textEvent.comfyScript();
            JSON readJSON = parse(apiScript);
            readJSON.putByPath("48.inputs.text", this.topic);
            readJSON.putByPath("193.inputs.text", this.topic);
            readJSON.putByPath("194.inputs.text", this.titleRef);
            promptBody.setPrompt(readJSON.toBean(HashMap.class));
            getComfyuiTaskProduct().sendComfyuiStartMessage(ComfyuiStartEvent.builder()
                    .event(textEvent).promptBody(promptBody)
                    .clientId(promptBody.getClient_id())
                    .build());
        } else {
            log.error("[{}]:[{}] 停止运行下次任务：{}:{}", this.clientId,  super.isKeepRunning(),  TITLE_HASHTAGS_MAIN, this.topic);
        }
    }
}
