package cn.callfans.social.api.config.server.comfyui.websocket.event;

import cn.callfans.social.api.config.server.comfyui.client.ComfyuiClient;
import cn.callfans.social.api.config.api.comfyui.dto.PromptHistory;
import cn.callfans.social.api.config.server.comfyui.websocket.anno.Path;
import cn.callfans.social.api.config.api.comfyui.workflow.WorkflowInvoker;
import cn.callfans.social.api.config.api.enums.ComfyuiTask;
import cn.hutool.extra.spring.SpringUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static cn.callfans.social.api.config.api.enums.ComfyuiTask.CREATE_IMAGE;
import static cn.callfans.social.api.config.api.enums.ComfyuiTask.IMAGE_2_TEXT;

/**
 * @描述：生成tag、mainText
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月14日 19:15
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Path("/titleHashtagsMain")
@Slf4j
public class TitleHashtagsMainTextEvent extends AbstractEvent implements WorkflowInvoker {


    public TitleHashtagsMainTextEvent(ComfyuiTask comfyuiTask, String minio, String taskRef, boolean keepRunning) {
        this.comfyuiTask = comfyuiTask;
        super.taskRef = taskRef;
        super.minioAddress = minio;
        super.keepRunning = keepRunning;
    }

    @Override
    public String comfyScript() {
        return readFileFromClasspath("script/title_hashtags_maintext.json");
    }

    @Override
    public String extra() {
        return readFileFromClasspath("script/title_hashtags_maintext.json");
    }

    @Override
    public Map<String, String> getResult() {
        Map<String, String> result = new HashMap<>();
        if (null == this.callbackResult) return result;
        result.put("title", String.valueOf(this.callbackResult.get("120", JSONObject.class)
                .get("text", List.class).get(0)));
        result.put("hashTags", String.valueOf(this.callbackResult.get("122", JSONObject.class)
                .get("text", List.class).get(0)));
        List text = this.callbackResult.get("123", JSONObject.class)
                .get("text", List.class);
        if (null != text && !text.isEmpty()) { result.put("mainText", String.valueOf(text.get(0))); }
        return result;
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
                    && "error".equals(structure.get("status_str", String.class));
        }
        this.callbackResult = JSONUtil.parseObj(structure.get("outputs"));
        return JSONUtil.parseObj(structure.get("outputs"));
    }


    @Override
    public boolean hasNext() {
        return true;
    }

    @Override
    public ComfyuiTask getNext() {
        return CREATE_IMAGE;
    }

    @Override
    public void doNext() {
//        if (super.isKeepRunning() && StrUtil.isNotBlank(super.taskRef)) {
//            PromptBody promptBody = new PromptBody();
//            promptBody.setClient_id(this.clientId);
//            promptBody.setApi("template");
//            AbstractEvent textEvent = getEvent(EventParam.builder().minIoAddress(super.minioAddress)
//                    .taskRef(super.taskRef).comfyuiTask(IMAGE_2_TEXT).build());
//            String[] fileSplit = super.taskRef.split("\\.");
//            String fileSuffix = fileSplit[fileSplit.length -1];
//            String apiScript = textEvent.comfyScript();
//            JSON readJSON = parse(apiScript);
//            String[] fileName = super.taskRef.split("/");
//            if (Arrays.stream(imageSuffixes).anyMatch(suffix-> suffix.equalsIgnoreCase(fileSuffix))) {
//                readJSON.putByPath("19.inputs.value",
//                        super.minioAddress.concat("/social-media/" + fileName[fileName.length -1]));
//            } else {
//                readJSON.putByPath("61.inputs.value",
//                        super.minioAddress.concat("/social-media/" + fileName[fileName.length -1]));
//            }
//            promptBody.setPrompt(readJSON.toBean(HashMap.class));
//            getComfyuiTaskProduct().sendComfyuiStartMessage(ComfyuiStartEvent.builder()
//                    .event(textEvent).promptBody(promptBody)
//                    .clientId(promptBody.getClient_id())
//                    .build());
//        } else {
            log.error("[{}]:[{}] 停止运行下次任务：{}", this.clientId,  super.isKeepRunning(), IMAGE_2_TEXT);
//        }
    }

    @Override
    public Boolean isError() {
        return this.isError;
    }
}