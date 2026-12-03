package cn.callfans.social.api.config.server.comfyui.websocket.event;

import cn.callfans.social.api.config.server.comfyui.client.ComfyuiClient;
import cn.callfans.social.api.config.api.comfyui.dto.PromptBody;
import cn.callfans.social.api.config.api.comfyui.dto.PromptHistory;
import cn.callfans.social.api.config.server.comfyui.websocket.anno.Path;
import cn.callfans.social.api.config.server.comfyui.websocket.event.respond.Respond;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.spring.SpringUtil;
import cn.hutool.json.JSON;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;

import java.util.HashMap;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static cn.hutool.json.JSONUtil.parse;

@Path("/hotPost")
@Slf4j
public class HotPostOCREvent extends AbstractEvent {

    private ThreadPoolExecutor executor = new ThreadPoolExecutor(4, 10,
            0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(1024));

    @Override
    public String comfyScript() {
//        URL url = ResourceUtil.getResource("script/personal-0725-001.json");
        return readFileFromClasspath("script/hotPost_api.json");
    }

    @Override
    String extra() {
//        URL url = ResourceUtil.getResource("script/personal-0725-001.json");
        return readFileFromClasspath("script/hotPost_workflow.json");
    }


    /**
     * 统计数据
     *
     * @param payload
     * @return
     * @throws ExecutionException
     * @throws InterruptedException
     */
    @Path("/getInfo")
    public Respond getInfo(JSONObject payload) throws ExecutionException, InterruptedException {

        log.info("进入profile.getInfo");

        // 参考样图
        String hotPostImg = payload.getStr("hotPostImg");
        if (StrUtil.isBlank(hotPostImg)) {
            Respond respond = new Respond();
            respond.setType("execution_error");
            respond.setErrMsg("请上传统计页截图");
            respond.addAttribute("exception_message", "请上传热帖主页截图");
            return respond;
        }


        return executor.submit(() -> {

            try {
                PromptBody promptBody = new PromptBody();
                promptBody.setClient_id(clientId);


                String apiScript = this.comfyScript();

                JSON readJSON = parse(apiScript);

                readJSON.putByPath("652.inputs.url", hotPostImg);


                promptBody.setPrompt(readJSON.toBean(HashMap.class));

//                String extra = this.extra();
//                promptBody.setExtra_data(toBean(extra, HashMap.class));

                Respond respond = new Respond();

                return accessComfy(respond, promptBody, 1);
            } catch (Exception e) {
                log.error("comfy ui 访问失败了：", e);
                e.printStackTrace();
                throw e;
            }

        }).get();

    }

    public static <T> T dataNotAllowedNull(T data, T defaultData) {

        if (Objects.isNull(data)) {
            if (Objects.isNull(defaultData)) {
                throw new ArgumentNotAllowNullException("至少给定一个默认值");
            }
            return defaultData;
        }

        return data;
    }

    @Override
    public JSONObject callback(JSONObject finished) {
        try {
            finished.putOpt("type", "finished");
            finished.set("clientId", clientId);

            String promptId = finished.getByPath("data.prompt_id", String.class);
            ComfyuiClient comfyuiClient = SpringUtil.getBean(ComfyuiClient.class);


            PromptHistory history = comfyuiClient.history(promptId);
            if (Objects.isNull(history) || history.isEmpty()) {
                return JSONUtil.parseObj("{}");
            }
            JSONObject structure = JSONUtil.parseObj(history.get(promptId));
            JSONObject outputs = JSONUtil.parseObj(structure.get("outputs"));

            // 热帖详情
            String hotPostInfo = outputs.getByPath("811.text[0]", String.class);
            // 处理换行导致json格式错误
            hotPostInfo = hotPostInfo.replaceAll("\n", "");
            finished.putByPath("data.hotPostInfo", JSONUtil.parse(hotPostInfo));

            this.callbackResult = finished;
        } catch (Exception e) {
            log.error("comfy ui 访问失败了：", e);
        }

        return finished;
    }

}
