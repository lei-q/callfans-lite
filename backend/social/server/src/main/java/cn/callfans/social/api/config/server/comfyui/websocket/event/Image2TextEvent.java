package cn.callfans.social.api.config.server.comfyui.websocket.event;

import cn.callfans.social.api.config.api.comfyui.dto.PromptBody;
import cn.callfans.social.api.config.api.comfyui.dto.PromptHistory;
import cn.callfans.social.api.config.api.comfyui.workflow.WorkflowInvoker;
import cn.callfans.social.api.config.api.enums.ComfyuiTask;
import cn.callfans.social.api.config.server.comfyui.client.ComfyuiClient;
import cn.callfans.social.api.config.server.comfyui.mq.envet.ComfyuiStartEvent;
import cn.callfans.social.api.config.server.comfyui.websocket.anno.Path;
import cn.callfans.social.api.config.server.comfyui.websocket.event.param.EventParam;
import cn.hutool.extra.spring.SpringUtil;
import cn.hutool.json.JSON;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static cn.callfans.social.api.config.api.enums.ComfyuiTask.CUSTOM_SM;
import static cn.hutool.json.JSONUtil.parse;

/**
 * @描述：自定义社交媒体文案生成
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月12日 16:35
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Path("/image2text")
@Slf4j
@Getter
public class Image2TextEvent extends AbstractEvent implements WorkflowInvoker {

    private final String taskRefSuffix;

    private String mainTextRef;

    public Image2TextEvent(ComfyuiTask comfyuiTask, boolean keepRunning, String taskRef) {
        this.comfyuiTask = comfyuiTask;
        super.keepRunning = keepRunning;
        super.taskRef = taskRef;
        this.taskRefSuffix = super.taskRef.split("\\.")[super.taskRef.split("\\.").length -1];
    }

    @Override
    public String comfyScript() {
        String[] split = super.taskRef.split("\\.");
        String fileSuffix = split[split.length - 1];
        if (Arrays.stream(imageSuffixes).anyMatch(suffix -> suffix.equalsIgnoreCase(fileSuffix))) {
            return readFileFromClasspath("script/image2text.json");
        } else if (Arrays.stream(videoSuffixes).anyMatch(suffix -> suffix.equalsIgnoreCase(fileSuffix))) {
            return readFileFromClasspath("script/video2text.json");
        }
        this.setIsError(true);
        this.setErrorMessage("素材文件格式错误");
        return null;
    }

    @Override
    public String extra() {
        return readFileFromClasspath("script/image2text.json");
    }


    @Override
    public Map<String, String> getResult() {
        if (this.callbackResult == null) {
            return new HashMap<>();
        }
        Map<String, String> objectObjectHashMap = new HashMap<>();
        String s;
        if (Arrays.stream(imageSuffixes).anyMatch(suffix -> suffix.equalsIgnoreCase(this.taskRefSuffix))) {
            s = JSONUtil.parseObj(this.callbackResult.get("12", JSONObject.class)
                            .get("text", JSONArray.class).get(0))
                    .get("text", String.class);

        } else {
            s =  JSONUtil.parseObj(this.callbackResult.get("74", JSONObject.class)
                            .get("text", JSONArray.class).get(0))
                    .get("text", String.class);
        }
        this.mainTextRef = s;
        objectObjectHashMap.put("mainTextRef", s);
        return objectObjectHashMap;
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
            if (this.isError) {
                this.setErrorMessage("ai服务任务执行错误");
            }
        }
        this.callbackResult = JSONUtil.parseObj(structure.get("outputs"));
        return JSONUtil.parseObj(structure.get("outputs"));
    }

    @Override
    public Boolean isError() {
        return this.isError;
    }

    @Override
    public boolean hasNext() {
        return true;
    }
    public ComfyuiTask getNext() {
        return CUSTOM_SM;
    }

    @Override
    public void doNext() {
        if (super.isKeepRunning()) {
            PromptBody promptBody = new PromptBody();
            promptBody.setClient_id(this.clientId);
            promptBody.setApi("template");
            AbstractEvent textEvent = getEvent(EventParam.builder().comfyuiTask(CUSTOM_SM)
                    .taskRef(super.taskRef).topic(this.mainTextRef).minIoAddress(super.minioAddress).build());;
            String apiScript = textEvent.comfyScript();
            JSON readJSON = parse(apiScript);
            readJSON.putByPath("197.inputs.text", this.mainTextRef);
            promptBody.setPrompt(readJSON.toBean(HashMap.class));
            getComfyuiTaskProduct().sendComfyuiStartMessage(ComfyuiStartEvent.builder()
                    .event(textEvent).promptBody(promptBody)
                    .clientId(promptBody.getClient_id())
                    .build());
        } else {
            log.error("[{}]:[{}] 停止运行下次任务：{}", this.clientId,  super.isKeepRunning(), CUSTOM_SM);
        }
    }
}
