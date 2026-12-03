package cn.callfans.social.api.config.server.forest.openai;

import cn.callfans.commons.config.DB;
import cn.callfans.commons.utils.DateUtils;
import com.baomidou.dynamic.datasource.annotation.DS;
import jakarta.annotation.Resource;
import lombok.Data;
import okhttp3.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.TimeUnit;


@Service
@DS(DB.CS)

public class StreamAnalysisService {

    private static final Logger LOGGER = LoggerFactory.getLogger(StreamAnalysisService.class);

    /**
     * API 地址
     */
    @Value("${openai.api.url:https://openai.weavex.tech/v1/chat/completions}")
    private String apiUrl;
    /**
     * API 令牌（实际项目中应从配置或安全存储中获取）
     */
    @Value("${openai.api.token:}")
    private String apiToken;

    @Resource
    private MessageSource messageSource;


    /**
     * 设置流式分析
     * @param groupName 群聊名称
     * @param collectTime 采集时间
     * @param chatMessages 群聊内容
     * @param selectedPrompt 系统提示词
     */
    public AnalysisResult setupStreamAnalysis(String groupName, String collectTime, List<String> chatMessages, String selectedPrompt) {
        LOGGER.info("=== 开始流式分析 ===");
        // 构建提示词
        String prompt = String.format("群聊内容：%s",
                chatMessages);
        // 构建请求体 JSON
        JSONObject jsonBody = new JSONObject();
        jsonBody.put("model", "deepgeminipro");
        // 构建消息数组
        JSONArray messages = new JSONArray();
        // 添加系统消息
        JSONObject systemMessage = new JSONObject();
        systemMessage.put("role", "system");
        systemMessage.put("content", selectedPrompt);
        messages.put(systemMessage);
        // 添加用户消息
        JSONObject userMessage = new JSONObject();
        userMessage.put("role", "user");
        userMessage.put("content", prompt);
        messages.put(userMessage);
        jsonBody.put("messages", messages);
        jsonBody.put("stream", true); // 启用流式响应
        jsonBody.put("temperature", 1);
        jsonBody.put("top_p", 1);
        // 构建请求
        MediaType mediaType = MediaType.parse("application/json; charset=utf-8");
        RequestBody body = RequestBody.create(mediaType, jsonBody.toString());
        Request request = new Request.Builder()
                .url(apiUrl)
                .header("X-Api-Key", apiToken)
                .header("X-Stainless-Retry-Count", "0")
                .header("X-Stainless-Timeout", "600")
                .header("X-Title", "Cherry Studio")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) CherryStudio/1.5.11 Chrome/138.0.7204.243 Electron/37.4.0 Safari/537.36")
                .header("Authorization", "Bearer " + apiToken)
                .header("Content-Type", "application/json")
                .post(body)
                .build();

        // 发送请求并处理流式响应
        OkHttpClient client = new OkHttpClient.Builder().connectTimeout(50, TimeUnit.SECONDS)
                .readTimeout(50, TimeUnit.SECONDS).writeTimeout(50, TimeUnit.SECONDS)
                .build();
        AnalysisResult result = new AnalysisResult("", "", "", "", Boolean.TRUE, "");
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                LOGGER.error("请求失败: " + response.code() + " - " + response.message());
                if (response.body() != null) {
                    LOGGER.error("错误响应: " + response.body().string());
                }
                String message = messageSource.getMessage("open.ai.server.resp.fail",
                        null, "openai响应体为空", LocaleContextHolder.getLocale());
                return new AnalysisResult("", "", "", "", Boolean.FALSE, message);
            }

            // 处理流式响应，传递群聊名称和采集时间
            result = processStreamResponse(response, groupName);

            // 输出分析结果到控制台
//            return outputAnalysisResult(result);
//            return result;
            // 生成 MD 文档（分别生成两个文件）
            generateMarkdownReports(groupName, collectTime, result.getReasoning(), result.getContent());

        } catch (IOException e) {
            LOGGER.error("网络错误: " + e.getMessage());
            e.printStackTrace();
        }
        return result;
    }

    /**
     * 分析结果封装类
     */
    @Data
    public static class AnalysisResult {
        private String reasoningFileName;
        // 2. 生成最终结果文件
        private String finalFileName;
        private String reasoning; // 分析过程
        private String content;   // 最终结果
        private Boolean success;
        private String msg;

        public AnalysisResult(String reasoningFileName, String finalFileName, String reasoning, String content, Boolean success, String msg) {
            this.reasoningFileName = reasoningFileName;
            this.finalFileName = finalFileName;
            this.reasoning = reasoning;
            this.content = content;
            this.success = success;
            this.msg = msg;
        }
    }

    /**
     * 处理流式响应，记录分析过程信息
     * @return 分析结果
     */
    private AnalysisResult processStreamResponse(Response response, String groupName) throws IOException {
        ResponseBody responseBody = response.body();
        if (responseBody == null) {
            LOGGER.error("响应体为空");
            return new AnalysisResult("", "", "", "", Boolean.FALSE, "响应体为空");
        }

        StringBuilder accumulatedReasoning = new StringBuilder(); // 分析过程
        StringBuilder accumulatedFinal = new StringBuilder();     // 最终结果
        boolean isFirstChunk = true;

        LOGGER.info("=== 分析过程信息 ===");

        try (InputStream inputStream = responseBody.byteStream();
             BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {

            String line;

            // 逐行读取流式响应
            while ((line = reader.readLine()) != null) {
                // 跳过空行
                if (line.isEmpty()) {
                    continue;
                }

                // 跳过事件流注释
                if (line.startsWith(":")) {
                    continue;
                }

                // 检查是否结束
                if (line.equals("data: [DONE]")) {
                    LOGGER.info("分析完成！");
                    break;
                }

                // 解析数据行
                if (line.startsWith("data: ")) {
                    String data = line.substring(6); // 移除 "data: " 前缀
                    try {
                        // 解析 JSON
                        JSONObject chunk = new JSONObject(data);

                        // 提取分析过程信息
                        if (chunk.has("choices")) {
                            JSONArray choices = chunk.getJSONArray("choices");
                            for (int i = 0; i < choices.length(); i++) {
                                JSONObject choice = choices.getJSONObject(i);
                                if (choice.has("delta")) {
                                    JSONObject delta = choice.getJSONObject("delta");

                                    // 处理分析过程（reasoning_content）
                                    if (delta.has("reasoning_content")) {
                                        String reasoningContent = delta.getString("reasoning_content");
                                        if (!reasoningContent.isEmpty()) {
                                            if (isFirstChunk) {
                                                LOGGER.info("分析过程: ");
                                                isFirstChunk = false;
                                            }
                                            LOGGER.debug(reasoningContent); // 实时输出分析过程
                                            accumulatedReasoning.append(reasoningContent); // 累积分析过程
                                        }
                                    }
                                    // 处理最终结果（content）
                                    else if (delta.has("content")) {
                                        String content = delta.getString("content");
                                        if (!content.isEmpty()) {
                                            if (accumulatedFinal.length() == 0) {
                                                LOGGER.info("\n=== 最终结果 ===");
                                            }
                                            LOGGER.info(content); // 实时输出最终结果
                                            accumulatedFinal.append(content); // 累积最终结果
                                        }
                                    }
                                }
                            }
                        }
                    } catch (Exception e) {
                        LOGGER.error("解析响应块失败: " + e.getMessage());
                        LOGGER.error("原始数据: " + data);
                    }
                }
            }

        } finally {
            responseBody.close();
        }
        String message = messageSource.getMessage("open.ai.server.resp.success",
                null, "成功", LocaleContextHolder.getLocale());
        return new AnalysisResult(
                 "_过程_"  + DateUtils.getDate() + ".md",
                "_结果_" + DateUtils.getDate() + ".md",
                accumulatedReasoning.toString(), accumulatedFinal.toString(), Boolean.TRUE, message
        );
    }

    /**
     * 输出分析结果到控制台
     */
    private void outputAnalysisResult(AnalysisResult result) {
        LOGGER.info("\n=== 完整分析结果 ===");
        LOGGER.info("分析过程:\n" + result.getReasoning());
        LOGGER.info("\n最终结果:\n" + result.getContent());
    }

    /**
     * 生成 Markdown 文档（分别生成分析过程和最终结果文件）
     * @param groupName 群聊名称
     * @param collectTime 采集时间
     * @param reasoningContent 分析过程内容
     * @param finalContent 最终结果内容
     */
    private void generateMarkdownReports(String groupName, String collectTime, String reasoningContent, String finalContent) {
        // 生成时间戳
        String timestamp = LocalDateTime.now()
                .format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));

        // 1. 生成分析过程文件
        String reasoningFileName = "过程_" + timestamp + ".md";
        generateMarkdownFile(reasoningFileName, groupName, collectTime, "分析过程", reasoningContent);

        // 2. 生成最终结果文件
        String finalFileName = "结果_" + timestamp + ".md";
        generateMarkdownFile(finalFileName, groupName, collectTime, "最终结果", finalContent);
    }

    /**
     * 生成单个 Markdown 文件
     * @param fileName 文件名
     * @param groupName 群聊名称
     * @param collectTime 采集时间
     * @param contentTitle 内容标题
     * @param content 内容
     */
    private void generateMarkdownFile(String fileName, String groupName, String collectTime, String contentTitle, String content) {
        // 构建 MD 内容
        StringBuilder mdContent = new StringBuilder();

        // 添加标题
        mdContent.append("# 群聊分析报告\n\n");

        // 添加基本信息
        mdContent.append("## 基本信息\n");
        mdContent.append("- **群聊名称**：").append(groupName).append("\n");
        mdContent.append("- **采集时间**：").append(collectTime).append("\n");
        mdContent.append("- **分析时间**：").append(LocalDateTime.now()
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))).append("\n\n");

        // 添加内容
        mdContent.append("## ").append(contentTitle).append("\n");
        mdContent.append(content).append("\n\n");

        // 添加尾部信息
        mdContent.append("---\n");
        mdContent.append("*报告由系统自动生成*");

        // 写入文件
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(fileName, StandardCharsets.UTF_8))) {
            writer.write(mdContent.toString());
            LOGGER.info("=== MD 文档生成成功 ===");
            LOGGER.info("文件路径：" + System.getProperty("user.dir") + "/" + fileName);
        } catch (IOException e) {
            LOGGER.error("生成 MD 文档失败：" + e.getMessage());
            e.printStackTrace();
        }
    }
}