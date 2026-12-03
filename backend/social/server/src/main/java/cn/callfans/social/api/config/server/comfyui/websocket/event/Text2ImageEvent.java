/**
 * <pre>
 *
 *     String event = "";
 *             switch (event) {
 *                 case "":
 *                 case "person":
 *                     readJSON.putByPath("16.inputs.性别", "女性");
 *                     readJSON.putByPath("183.inputs.subject", "--- human - all");
 *                     break;
 *                 case "person.male":
 *                     readJSON.putByPath("16.inputs.性别", "男性");
 *                     break;
 *                 case "person.female":
 *                     readJSON.putByPath("16.inputs.性别", "女性");
 *                     break;
 *                 case "cat" :
 *                     readJSON.putByPath("183.inputs.custom_subject", "");
 *                     readJSON.putByPath("183.inputs.seed", Arrays.asList("48", 0));
 *                     readJSON.putByPath("183.inputs.subject", "animal - cat");
 *                     break;
 *                 case "dog":
 *                     readJSON.putByPath("183.inputs.custom_subject", "");
 *                     readJSON.putByPath("183.inputs.seed", Arrays.asList("48", 0));
 *                     readJSON.putByPath("183.inputs.subject", "animal - dog");
 *                     break;
 *             }
 *
 *
 * </pre>
 */


package cn.callfans.social.api.config.server.comfyui.websocket.event;

import cn.callfans.social.api.config.api.comfyui.dto.PromptBody;
import cn.callfans.social.api.config.server.comfyui.websocket.anno.Path;
import cn.callfans.social.api.config.server.comfyui.websocket.event.respond.Respond;
import cn.hutool.json.JSON;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Path("/Text2Image")
@Slf4j
public class Text2ImageEvent extends AbstractEvent {

    private ThreadPoolExecutor executor = new ThreadPoolExecutor(4, 10,
            0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(1024));

    @Override
    public String comfyScript() {
//        URL url = ResourceUtil.getResource("script/personal-0725-001.json");
        return readFileFromClasspath("script/personal-0725-001.json");
    }

    @Override
    String extra() {
        return "";
    }

    @Path("/animal/cat")
    public Respond animal(JSONObject payload) throws ExecutionException, InterruptedException {

        log.info("5 进入事件内部");

        return executor.submit(() -> {

            try {
                PromptBody promptBody = new PromptBody();
                promptBody.setClient_id(clientId);


                log.info("读取 comfy ui json 文件 :{}", this.comfyScript());


                JSON readJSON = JSONUtil.parse(this.comfyScript());
                readJSON.putByPath("183.inputs.custom_subject", "");
                readJSON.putByPath("183.inputs.seed", Arrays.asList("48", 0));
                readJSON.putByPath("183.inputs.subject", "animal - cat");

                promptBody.setPrompt(readJSON.toBean(HashMap.class));

                Respond respond = new Respond();
                accessComfy(respond, promptBody);
                return respond;
            } catch (Exception e) {
                log.error("comfy ui 访问失败了：", e);
                e.printStackTrace();
                throw e;
            }

        }).get();


    }


    @Path("/things")
    public Respond things(JSONObject payload) throws ExecutionException, InterruptedException {
        if(Objects.isNull(payload) || !payload.containsKey("tips")){
            Respond respond = new Respond();
            respond.setErrMsg("提示词必填");
            return respond;
        }
        String tips = payload.getStr("tips");
        return executor.submit(() -> {

            try {
                PromptBody promptBody = new PromptBody();
                promptBody.setClient_id(clientId);


                log.info("读取 comfy ui json 文件 :{}", this.comfyScript());


                JSON readJSON = JSONUtil.parse(this.comfyScript());
                readJSON.putByPath("19.inputs.text", Arrays.asList("353", 0));
                readJSON.putByPath("110.inputs.text", Arrays.asList("353", 0));
                readJSON.putByPath("353.inputs.positive", tips);

                promptBody.setPrompt(readJSON.toBean(HashMap.class));

                Respond respond = new Respond();
                accessComfy(respond, promptBody);
                return respond;
            } catch (Exception e) {
                log.error("comfy ui 访问失败了：", e);
                e.printStackTrace();
                throw e;
            }

        }).get();

    }

    @Path("/human/all")
    public Respond human(JSONObject payload) throws ExecutionException, InterruptedException {

        PromptBody promptBody = new PromptBody();
        promptBody.setClient_id(clientId);

        JSON readJSON = JSONUtil.parse(comfyScript());
        readJSON.putByPath("16.inputs.性别", "女性");
        readJSON.putByPath("183.inputs.subject", "--- human - all");

        promptBody.setPrompt(readJSON.toBean(HashMap.class));
        Respond respond = new Respond();
        accessComfy(respond, promptBody);
        return respond;

    }

}
