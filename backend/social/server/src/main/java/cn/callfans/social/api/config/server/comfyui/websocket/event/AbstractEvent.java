package cn.callfans.social.api.config.server.comfyui.websocket.event;

import cn.callfans.social.api.config.api.comfyui.client.rlt.PromptRlt;
import cn.callfans.social.api.config.api.comfyui.client.rlt.QueueRlt;
import cn.callfans.social.api.config.api.comfyui.dto.PromptBody;
import cn.callfans.social.api.config.api.enums.ComfyuiTask;
import cn.callfans.social.api.config.server.comfyui.client.ComfyuiClient;
import cn.callfans.social.api.config.server.comfyui.mq.product.ComfyuiTaskProduct;
import cn.callfans.social.api.config.server.comfyui.websocket.cglib.EventInvoke;
import cn.callfans.social.api.config.server.comfyui.websocket.event.param.EventParam;
import cn.callfans.social.api.config.server.comfyui.websocket.event.respond.Respond;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.spring.SpringUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.github.benmanes.caffeine.cache.Cache;
import com.gy.android.exception.BusinessException;
import lombok.Data;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static cn.callfans.social.api.config.api.enums.ComfyuiTask.*;

@Data
@Slf4j
public abstract class AbstractEvent {

    /**
     * 客户端 id
     */
    protected String clientId;
    /**
     * 监听器
     */
    protected EventInvoke.Listener listener;

    protected JSONObject callbackResult;

    private ComfyuiClient comfyuiClient;

    private ComfyuiTaskProduct comfyuiTaskProduct;

    protected Boolean isError = Boolean.FALSE;

    @Getter
    protected String errorMessage;

    protected String topic;

    protected String taskRef;

    protected String minioAddress;

    protected ComfyuiTask comfyuiTask;

    public static final String COMFYUI_LOCK = "comfyui:lock";

    protected boolean keepRunning;

    /**
     * 读取 comfy api
     *
     * @return 文件
     */
    public abstract String comfyScript();

    public Map<String, String> getResult() {
        return new HashMap<>();
    }

    public boolean hasNext() {
        return false;
    }

    public ComfyuiTask getNext() {
        return null;
    }

    public void doNext() {

    }

    public Boolean isError() {
        return false;
    }

    public static String readFileFromClasspath(String fileName) {
        try {
            ClassPathResource resource = new ClassPathResource(fileName);
            if (resource.exists()) {
                byte[] bytes = resource.getInputStream().readAllBytes();
                return new String(bytes);
            } else {
                return null;
            }
        } catch (IOException e) {
            e.printStackTrace();
            return null;
        }
    }

    public static AbstractEvent getEvent(EventParam param) {
        return switch (param.getComfyuiTask()) {
            case CUSTOM_SM -> new CustomizedSocialGeneration(param.getTopic(), param.getMainTextRef(), param.getTopic(), param.getComfyuiTask(),
                    param.getTaskRef(), param.getMinIoAddress(), param.isKeepRunning());
            case IMAGE_2_TEXT -> new Image2TextEvent(param.getComfyuiTask(), param.isKeepRunning(), param.getTaskRef());
            case TITLE_HASHTAGS_MAIN -> new TitleHashtagsMainTextEvent(param.getComfyuiTask(), param.getMinIoAddress(),
                    param.getTaskRef(), param.isKeepRunning());
            case CREATE_IMAGE -> throw new BusinessException("aigc生图工作流后台运行，暂忽略");
        };
    }

    /**
     * 访问 comfy
     *
     * @param respond
     * @param promptBody
     */
    protected Respond accessComfy(Respond respond, PromptBody promptBody) {

        log.info("4 尝试访问 comfy ui");

        log.info("api 参数 :{}", StrUtil.subWithLength(JSONUtil.toJsonStr(promptBody), 0, 1024));

        ComfyuiClient comfyuiClient = SpringUtil.getBean(ComfyuiClient.class);

        // 触发提示词任务
        long start = System.currentTimeMillis();
        PromptRlt prompt = null;
        try {
            prompt = comfyuiClient.prompt(promptBody);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        long end = System.currentTimeMillis();
        System.out.println("(end - start) = " + (end - start));
        if (CollUtil.isNotEmpty(prompt.getNode_errors())) {
            respond.setType("execution_error");
            respond.setErrMsg("执行失败");
            respond.addAttribute("exception_message", prompt.getNode_errors());
        }

        Cache<String, AbstractEvent> comfyEvent = SpringUtil.getBean("comfyEvent");
        comfyEvent.put(prompt.getPrompt_id(), this);

        return respond;
    }

    /**
     * 访问 comfy
     *
     * @param respond
     * @param promptBody
     */
    protected Respond accessComfy(Respond respond, PromptBody promptBody, Integer batchFrequency) {

        for (int i = 0; i < batchFrequency; i++) {
            accessComfy(respond, promptBody);
            if (!respond.isOk()) {
                return respond;
            }
        }

        return respond;

    }

    abstract String extra();

    public JSONObject callback(JSONObject finished) throws Exception {
        return finished;
    }

    /**
     * 当前任务是否在运行中
     * @return
     */
    public boolean aigcIsInRunning() {
        QueueRlt queue = null;
        try {
            queue = this.getComfyuiClient().getQueue();
        } catch (Exception e) {
            log.error(e.getMessage());
        }
        boolean running = Boolean.FALSE;
        if (Objects.isNull(queue) || (queue.getQueue_running().isEmpty() && queue.getQueue_pending().isEmpty())) {
            log.info("执行中队列及等待中队列为空，变更状态执行同步");
            return running;
        }

        List<Object> queueRunning = queue.getQueue_running();
        if (!queueRunning.isEmpty() && !JSONUtil.parseArray(queueRunning).isEmpty()) {
//            JSONArray runningQueues = JSONUtil.parseArray(queueRunning);
            running = Boolean.TRUE;
//            for (Object runningQueue : runningQueues) {
//                JSONArray objects = JSONUtil.parseArray(runningQueue);
//                if (!objects.get(0, Integer.class).equals(queueNum) && !objects.get(1, String.class).equals(promptId)) {
//                    log.info("{}: 队列中等待执行", promptId);
//
//                    break;
//                }
//            }
        }
        // 等待中队列
//        List<Object> queuePending = queue.getQueue_pending();
//        if (!queuePending.isEmpty()) {
//            JSONArray pendingQueues = JSONUtil.parseArray(queuePending);
//            for (Object pendingQueue : pendingQueues) {
//                JSONArray objects = JSONUtil.parseArray(pendingQueue);
//                if (objects.get(0, Integer.class).equals(queueNum) && objects.get(1, String.class).equals(promptId)) {
//                    log.info("{}: 队列中等待执行", promptId);
//                    return true;
//                }
//            }
//        }
        log.info("comfyui运行状态：{}", running);
        return running;
    }

    public ComfyuiClient getComfyuiClient() {
        if (this.comfyuiClient == null) {
            this.comfyuiClient = SpringUtil.getBean(ComfyuiClient.class);
        }
        return comfyuiClient;
    }

    public ComfyuiTaskProduct getComfyuiTaskProduct() {
        if (this.comfyuiTaskProduct == null) {
            this.comfyuiTaskProduct = SpringUtil.getBean(ComfyuiTaskProduct.class);
        }
        return this.comfyuiTaskProduct;
    }

    public static class ArgumentNotAllowNullException extends RuntimeException {
        public ArgumentNotAllowNullException() {
            super();
        }

        public ArgumentNotAllowNullException(String message) {
            super(message);
        }
    }
}
