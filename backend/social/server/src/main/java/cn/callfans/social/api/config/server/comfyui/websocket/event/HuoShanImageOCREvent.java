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

import cn.callfans.social.api.config.server.comfyui.client.ComfyuiClient;
import cn.callfans.social.api.config.api.comfyui.dto.PromptHistory;
import cn.callfans.social.api.config.server.comfyui.websocket.anno.Path;
import cn.callfans.social.api.config.server.comfyui.websocket.event.AbstractEvent;
import cn.hutool.extra.spring.SpringUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;

import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;


/**
 * 火山引擎生成图片
 */
@Path("/statistics")
@Slf4j
public class HuoShanImageOCREvent extends AbstractEvent {

    private ThreadPoolExecutor executor = new ThreadPoolExecutor(4, 10,
            0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(1024));

    @Override
    public String comfyScript() {
        return readFileFromClasspath("script/huoshanimage_workflow_api.json");
    }

    @Override
    String extra() {
        return readFileFromClasspath("script/huoshanimage_workflow.json");
    }

    @Override
    public JSONObject callback(JSONObject finished) throws Exception {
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

            // 图片详情
            String imageInfo = outputs.getByPath("12.text[0]", String.class);
            finished.putByPath("data.imageInfo", JSONUtil.parse(imageInfo));

            this.callbackResult = finished;

        return finished;
    }

}
