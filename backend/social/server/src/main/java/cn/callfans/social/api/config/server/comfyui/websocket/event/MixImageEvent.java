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
import cn.callfans.social.api.config.api.comfyui.dto.PromptBody;
import cn.callfans.social.api.config.api.comfyui.dto.PromptHistory;
import cn.callfans.social.api.config.server.comfyui.websocket.anno.Path;
import cn.callfans.social.api.config.server.comfyui.websocket.event.respond.Respond;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.spring.SpringUtil;
import cn.hutool.json.JSON;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;

import java.util.*;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static cn.hutool.json.JSONUtil.parse;
import static cn.hutool.json.JSONUtil.parseObj;


/**
 * 混合模式，支持通过切换实现文生图和图生图
 */
@Path("/mix2Image")
@Slf4j
public class MixImageEvent extends AbstractEvent {

    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(4, 10,
            0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(1024));

    @Override
    public String comfyScript() {
//        URL url = ResourceUtil.getResource("script/personal-0725-001.json");
        return readFileFromClasspath("script/mix2image_api.json");
    }

    @Override
    public String extra() {
//        URL url = ResourceUtil.getResource("script/personal-0725-001.json");
        return readFileFromClasspath("script/mix2image_workflow.json");
    }


    /**
     * 开始生成图片
     *
     * @param payload
     * @return
     * @throws ExecutionException
     * @throws InterruptedException
     */
    @Path("/generate")
    public Respond things(JSONObject payload) throws ExecutionException, InterruptedException {

        log.info("进入mix2Image.generate");

        // 模式
        ComfyMode mode = ComfyMode.modeType(payload.getStr("mode"));
        if (Objects.isNull(mode)) {
            Respond respond = new Respond();
            respond.setType("execution_error");
            respond.setErrMsg("请选择正确的模式");
            respond.addAttribute("exception_message", "请选择正确的模式");
            return respond;
        }

        if (!payload.containsKey("tips") || payload.getByPath("tips", JSONObject.class).isEmpty()) {
            Respond respond = new Respond();
            respond.setType("execution_error");
            respond.setErrMsg("请添加提示词");
            respond.addAttribute("exception_message", "请添加提示词");
            return respond;
        }

        // 随机强度
        Integer insanitylevel = 0;
        // 艺术风格
        String artist = "";
        // 类型
        String imagetype = "";
        // 特殊模式概率
        Integer imagemodechance = 0;
        // 主体
        String subject = "";
        // 自定义服装
        String custom_outfit = "";
        // 前缀
        String prompt_prefix = "";
        // 后缀
        String prompt_suffix = "";
        // 性别
        String humanoids_gender = "";
        // emoji
        Boolean emojis = null;
        // 基础模型
        String base_model = "";
        // prompt_enhancer
        String prompt_enhancer = "";
        // 自定义提示词
        String prompt_content = "";
        String lighting = "";
        // 模型
        String model = "";
        // 置信度
        Double threshold = 0.0;
        // 角色置信度
        Double character_threshold = 0.0;
        // 替换下划线
        Boolean replace_underscore = null;
        // 尾随逗号
        Boolean trailing_comma = null;
        // 排除标签
        String exclude_tags = "";

        switch (mode) {
            // 解析提示词
            case MODEL_FULL_AUTOMATIC_PORTRAIT -> {
                // 随机强度
                insanitylevel = dataNotAllowedNull(payload.getByPath("tips.insanitylevel", Integer.class), 5);
                // 艺术风格
                artist = dataNotAllowedNull(payload.getByPath("tips.artist", String.class), "fashion");
                // 类型
                imagetype = dataNotAllowedNull(payload.getByPath("tips.imagetype", String.class), "photograph");
                // 特殊模式概率
                imagemodechance = dataNotAllowedNull(payload.getByPath("tips.imagemodechance", Integer.class), 20);
                // 主体
                subject = dataNotAllowedNull(payload.getByPath("tips.subject", String.class), "human - generic");
                // 主体
//                var custom_subject = dataNotAllowedNull(payload.getByPath("tips.custom_subject", List.class), Arrays.asList("16", 0));
                // 自定义服装
                custom_outfit = dataNotAllowedNull(payload.getByPath("tips.custom_outfit", String.class), "");
                // 前缀
                prompt_prefix = dataNotAllowedNull(payload.getByPath("tips.prompt_prefix", String.class), "");
                // 后缀
                prompt_suffix = dataNotAllowedNull(payload.getByPath("tips.prompt_suffix", String.class), "");
                // 性别
                humanoids_gender = dataNotAllowedNull(payload.getByPath("tips.humanoids_gender", String.class), "female");
                // emoji
                emojis = dataNotAllowedNull(payload.getByPath("tips.emojis", Boolean.class), true);
                // 基础模型
                base_model = dataNotAllowedNull(payload.getByPath("tips.base_model", String.class), "SDXL");
                // prompt_enhancer
                prompt_enhancer = dataNotAllowedNull(payload.getByPath("tips.prompt_enhancer", String.class), "none");
            }
            case MODEL_REFERENCE_MAP -> {
                // 模型
                model = dataNotAllowedNull(payload.getByPath("tips.model", String.class), "wd-v1-4-moat-tagger-v2");
                // 置信度
                threshold = dataNotAllowedNull(payload.getByPath("tips.threshold", Double.class), 0.35);
                // 角色置信度
                character_threshold = dataNotAllowedNull(payload.getByPath("tips.character_threshold", Double.class), 0.85);
                // 替换下划线
                replace_underscore = dataNotAllowedNull(payload.getByPath("tips.replace_underscore", Boolean.class), false);
                // 尾随逗号
                trailing_comma = dataNotAllowedNull(payload.getByPath("tips.trailing_comma", Boolean.class), false);
                // 排除标签
                exclude_tags = dataNotAllowedNull(payload.getByPath("tips.exclude_tags", String.class), "");
            }
            case NODEL_CUSTOM -> {
                // 随机强度
                insanitylevel = dataNotAllowedNull(payload.getByPath("tips.insanitylevel", Integer.class), 5);
                // 艺术风格
                artist = dataNotAllowedNull(payload.getByPath("tips.artist", String.class), "all");
                // 类型
                imagetype = dataNotAllowedNull(payload.getByPath("tips.imagetype", String.class), "all");
                // 特殊模式概率
                imagemodechance = dataNotAllowedNull(payload.getByPath("tips.imagemodechance", Integer.class), 20);
                // 主体
                subject = dataNotAllowedNull(payload.getByPath("tips.subject", String.class), "animal - bird");
                // 自定义服装
                custom_outfit = dataNotAllowedNull(payload.getByPath("tips.custom_outfit", String.class), "");
                // 前缀
                prompt_prefix = dataNotAllowedNull(payload.getByPath("tips.prompt_prefix", String.class), "");
                // 后缀
                prompt_suffix = dataNotAllowedNull(payload.getByPath("tips.prompt_suffix", String.class), "");
                // 性别
                humanoids_gender = dataNotAllowedNull(payload.getByPath("tips.humanoids_gender", String.class), "all");
                // emoji
                emojis = dataNotAllowedNull(payload.getByPath("tips.emojis", Boolean.class), true);
                // 基础模型
                base_model = dataNotAllowedNull(payload.getByPath("tips.base_model", String.class), "SDXL");
                // prompt_enhancer
                prompt_enhancer = dataNotAllowedNull(payload.getByPath("tips.prompt_enhancer", String.class), "none");
                prompt_content = dataNotAllowedNull(payload.getByPath("tips.prompt_content", String.class), "");
                lighting = dataNotAllowedNull(payload.getByPath("tips.lighting", String.class), "none");
                // 随机种 应该是工作流自动生成的
//                String seed = dataNotAllowedNull(payload.getByPath("tips.seed", String.class), "594815666804961");
            }
        }


        // 图片比例
        String aspectRatio = payload.getStr("aspectRatio", "3:4");
        // 跑批次数
        Integer batchFrequency = payload.getInt("batchFrequency", 1);
        // 生图数量
        Integer imageQuantity = payload.getInt("imageQuantity", 1);

        // 是否使用参考样图
        Boolean isUseReferenceMap = payload.getBool("isUseReferenceMap", false);
        // 参考样图
        String useReferenceMap = payload.getStr("useReferenceMap");
        if ((ComfyMode.MODEL_REFERENCE_MAP.equals(mode) || isUseReferenceMap) && StrUtil.isBlank(useReferenceMap)) {
            Respond respond = new Respond();
            respond.setType("execution_error");
            respond.setErrMsg("请上传参考样图");
            respond.addAttribute("exception_message", "请上传参考样图");
            return respond;
        }
        // 是否指定人脸
        Boolean isDesignatedFace = payload.getBool("isDesignatedFace", false);
        // 指定人脸
        String designatedFace = payload.getStr("designatedFace");
        if (isDesignatedFace && StrUtil.isBlank(designatedFace)) {
            Respond respond = new Respond();
            respond.setType("execution_error");
            respond.setErrMsg("请上传人脸");
            respond.addAttribute("exception_message", "请上传人脸");
            return respond;
        }


        Integer finalInsanitylevel = insanitylevel;
        String finalArtist = artist;
        String finalImagetype = imagetype;
        Integer finalImagemodechance = imagemodechance;
        String finalSubject = subject;
        String finalCustom_outfit = custom_outfit;
        String finalPrompt_prefix = prompt_prefix;
        String finalPrompt_suffix = prompt_suffix;
        String finalHumanoids_gender = humanoids_gender;
        Boolean finalEmojis = emojis;
        String finalBase_model = base_model;
        String finalPrompt_enhancer = prompt_enhancer;
        String finalPrompt_content = prompt_content;
        String finalLighting = lighting;
        String finalPrompt_model = model;
        Boolean finalReplace_underscore = replace_underscore;
        Double finalCharacter_threshold = character_threshold;
        Double finalThreshold = threshold;
        Boolean finalTrailing_comma = trailing_comma;
        String finalExclude_tags = exclude_tags;
        return executor.submit(() -> {

            try {
                PromptBody promptBody = new PromptBody();
                promptBody.setClient_id(clientId);


                String apiScript = this.comfyScript();

                JSON readJSON = parse(apiScript);

                switch (mode) {
                    case MODEL_FULL_AUTOMATIC_PORTRAIT -> {
                        readJSON.putByPath("372.inputs.Input", 1);
                        // 随机强度
                        readJSON.putByPath("324.inputs.insanitylevel", finalInsanitylevel);
                        // 艺术风格
                        readJSON.putByPath("324.inputs.artist", finalArtist);
                        // 类型
                        readJSON.putByPath("324.inputs.imagetype", finalImagetype);
                        // 特殊模式概率
                        readJSON.putByPath("324.inputs.imagemodechance", finalImagemodechance);
                        // 主体
                        readJSON.putByPath("324.inputs.subject", finalSubject);
                        // 自定义服装
                        readJSON.putByPath("324.inputs.custom_outfit", finalCustom_outfit);
                        // 前缀
                        readJSON.putByPath("324.inputs.prompt_prefix", finalPrompt_prefix);
                        // 后缀
                        readJSON.putByPath("324.inputs.prompt_suffix", finalPrompt_suffix);
                        // 性别
                        readJSON.putByPath("324.inputs.humanoids_gender", finalHumanoids_gender);
                        // emoji
                        readJSON.putByPath("324.inputs.emojis", finalEmojis);
                        // 基础模型
                        readJSON.putByPath("324.inputs.base_model", finalBase_model);
                        // prompt_enhancer
                        readJSON.putByPath("324.inputs.prompt_enhancer", finalPrompt_enhancer);
                    }
                    case MODEL_REFERENCE_MAP -> {
                        readJSON.putByPath("372.inputs.Input", 2);
                        // 模型
                        readJSON.putByPath("365.inputs.model", finalPrompt_model);
                        // 置信度
                        readJSON.putByPath("365.inputs.threshold", finalThreshold);
                        // 角色置信度
                        readJSON.putByPath("365.inputs.character_threshold", finalCharacter_threshold);
                        // 替换下划线
                        readJSON.putByPath("365.inputs.replace_underscore", finalReplace_underscore);
                        // 尾随逗号
                        readJSON.putByPath("365.inputs.trailing_comma", finalTrailing_comma);
                        // 排除标签
                        readJSON.putByPath("365.inputs.exclude_tags", finalExclude_tags);
                    }
                    case NODEL_CUSTOM -> {
                        readJSON.putByPath("372.inputs.Input", 3);
                        // 随机强度
                        readJSON.putByPath("349.inputs.insanitylevel", finalInsanitylevel);
                        // 艺术风格
                        readJSON.putByPath("349.inputs.artist", finalArtist);
                        // 类型
                        readJSON.putByPath("349.inputs.imagetype", finalImagetype);
                        // 特殊模式概率
                        readJSON.putByPath("349.inputs.imagemodechance", finalImagemodechance);
                        // 主体
                        readJSON.putByPath("349.inputs.subject", finalSubject);
                        // 自定义服装
                        readJSON.putByPath("349.inputs.custom_outfit", finalCustom_outfit);
                        // 前缀
                        readJSON.putByPath("349.inputs.prompt_prefix", finalPrompt_prefix);
                        // 后缀
                        readJSON.putByPath("349.inputs.prompt_suffix", finalPrompt_suffix);
                        // 性别
                        readJSON.putByPath("349.inputs.humanoids_gender", finalHumanoids_gender);
                        // emoji
                        readJSON.putByPath("349.inputs.emojis", finalEmojis);
                        // 基础模型
                        readJSON.putByPath("349.inputs.base_model", finalBase_model);
                        // prompt_enhancer
                        readJSON.putByPath("349.inputs.prompt_enhancer", finalPrompt_enhancer);
                        readJSON.putByPath("375.inputs.prompt", finalPrompt_content);
                        readJSON.putByPath("375.inputs.lighting", finalLighting);
                        // seed
//                        readJSON.putByPath("349.inputs.seed", 2323323);
                    }
                }

                readJSON.putByPath("386.inputs.Input", isUseReferenceMap ? 1 : 2);
                if (isUseReferenceMap) {
                    String finalUseReferenceMap = useReferenceMap;
                    if (StrUtil.contains(finalUseReferenceMap, "https") && StrUtil.contains(finalUseReferenceMap, "10.0.3.223")) {
                        finalUseReferenceMap = StrUtil.replace(finalUseReferenceMap, StrUtil.subBefore(finalUseReferenceMap, "/", true), "http://10.0.3.227:9000/social-media");
                    }
                    readJSON.putByPath("521.inputs.image", finalUseReferenceMap);

                }
                readJSON.putByPath("385.inputs.Input", isDesignatedFace ? 1 : 2);
                if (isDesignatedFace) {
                    String finalDesignatedFace = designatedFace;
                    if (StrUtil.contains(finalDesignatedFace, "https") && StrUtil.contains(finalDesignatedFace, "10.0.3.223")) {
                        finalDesignatedFace = StrUtil.replace(finalDesignatedFace, StrUtil.subBefore(finalDesignatedFace, "/", true), "http://10.0.3.227:9000/social-media");
                    }
                    readJSON.putByPath("523.inputs.image", finalDesignatedFace);
                }


                // 图片比例
                readJSON.putByPath("351.inputs.aspect_ratio", aspectRatio);
                // 跑批次数
//                readJSON.putByPath("15.inputs.batch_size", batchFrequency);
                // 生图数量
                readJSON.putByPath("424.inputs.amount", imageQuantity);


                promptBody.setPrompt(readJSON.toBean(HashMap.class));

//                String extra = this.extra();
//                promptBody.setExtra_data(toBean(extra, HashMap.class));

                Respond respond = new Respond();
                return accessComfy(respond, promptBody, batchFrequency);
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

    /**
     * comfy 模式
     */
    public enum ComfyMode {
        /**
         * 全自动人像模型
         */
        MODEL_FULL_AUTOMATIC_PORTRAIT,
        /**
         * 参考图模型
         */
        MODEL_REFERENCE_MAP,
        /**
         * 自定义提示词
         */
        NODEL_CUSTOM,

        ;

        public static ComfyMode modeType(String name) {
            if (StrUtil.isBlank(name)) {
                return null;
            }
            if (!Arrays.stream(ComfyMode.values()).map(ComfyMode::name).toList().contains(name)) {
                return null;
            }
            return ComfyMode.valueOf(name);
        }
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
        JSONObject node = structure.getByPath("prompt[2]", JSONObject.class);
        JSONObject outputs = JSONUtil.parseObj(structure.get("outputs"));

        // 参考图提示词
        String prompt = outputs.getByPath("595.text[0]", String.class);
        finished.putByPath("data.prompt", prompt);

        // 全局提示词
        String global_prompt = outputs.getByPath("517.text[0]", String.class);
        finished.putByPath("data.global_prompt", global_prompt);

        // 人脸锁定图片
        String faceFilename = outputs.getByPath("516.images[0].filename", String.class);
        String faceType = outputs.getByPath("516.images[0].type", String.class);
        String faceSubfolder = outputs.getByPath("516.images[0].subfolder", String.class);
        String minioInfo4Face = outputs.getByPath("594.text[0]", String.class);
        if (StrUtil.isNotBlank(minioInfo4Face) && JSONUtil.isTypeJSON(minioInfo4Face)) {
            String imageFilename = JSONUtil.parseObj(JSONUtil.parseObj(minioInfo4Face).getJSONArray("results").get(0)).getStr("filename");
            String face = StrUtil.format("https://172.25.1.230:8045/social/oss/view/{}", imageFilename);
            finished.putByPath("data.face", face);
        }

        JSONArray imagesArray = outputs.getByPath("588.text[0]", JSONArray.class);
        if (imagesArray != null && !imagesArray.isEmpty()) {
            List<String> imageUrls = imagesArray.stream().map(imageInfo -> {
                JSONObject image = (JSONObject) imageInfo;
                String imageFilename = image.getStr("filename");
                return StrUtil.format("https://172.25.1.230:8045/social/oss/view/{}", imageFilename);
            }).toList();
            finished.putByPath("data.images", Collections.singletonList(imageUrls));
        } else {
            finished.putByPath("data.images", JSONUtil.parseArray("[null]"));
        }


        // 图片信息
        finished.putByPath("data.imageInfo.aspect_ratio", node.getByPath("351.inputs.aspect_ratio"));
        finished.putByPath("data.imageInfo.width", outputs.getByPath("383.text[0]"));
        finished.putByPath("data.imageInfo.height", outputs.getByPath("384.text[0]"));

        this.callbackResult = finished;

        return finished;
    }

    public static void main(String[] args) {
        String json = "{\"user\":{\"model\":{\"custom_subject\":[\"16\",0]}}}";
        JSONObject payload = parseObj(json);
        var custom_subject = dataNotAllowedNull(payload.getByPath("user.model.custom_subject", List.class), Arrays.asList("16", 0));
        System.out.println("custom_subject = " + custom_subject);
    }


}
