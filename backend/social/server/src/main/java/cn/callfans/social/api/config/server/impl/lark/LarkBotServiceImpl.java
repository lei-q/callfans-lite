package cn.callfans.social.api.config.server.impl.lark;

import cn.callfans.social.api.config.api.dto.lark.LarkBotSendDTO;
import cn.callfans.social.api.config.api.service.lark.LarkBotService;
import cn.callfans.commons.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.HashMap;
import java.util.List;
import java.util.Map;


@Service
@DS(DB.CS)

public class LarkBotServiceImpl implements LarkBotService {

    @Value("${lark.webhook.url}")
    private String webhookUrl;

//    @Resource
//    private JavaMailSender mailSender;

    /**
     * 发送消息
     *
     * @param larkBotSendDTO 消息参数
     */
    @Override
    public void sendMessage(LarkBotSendDTO larkBotSendDTO) {
        // 发送富文本消息
        try {
            sendPostMessage(larkBotSendDTO.getTitle(), larkBotSendDTO.getContent(), larkBotSendDTO.getUserId(), larkBotSendDTO.getPrompt());
        } catch (Exception e) {
           throw new BusinessException("发送失败" + e.getMessage());
        }
    }

    /**
     * 发送HTTP POST请求
     *
     * @param jsonBody 请求体
     * @throws Exception 异常
     */
    private void sendRequest(String jsonBody) throws Exception {
        try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
            HttpPost httpPost = new HttpPost(webhookUrl);
            httpPost.setHeader("Content-Type", "application/json");
            httpPost.setEntity(new StringEntity(jsonBody, "UTF-8"));

            try (CloseableHttpResponse response = httpClient.execute(httpPost)) {
                int statusCode = response.getStatusLine().getStatusCode();
                if (statusCode != 200) {
                    throw new RuntimeException("Request failed: HTTP " + statusCode);
                }
            }
        }
    }

    /**
     * 发送富文本消息
     *
     * @param title   标题
     * @param content 内容
     * @param userId  用户ID
     * @param prompt  提示信息
     * @throws Exception 异常
     */
    public void sendPostMessage(String title, String content, String userId, String prompt) throws Exception {
        ObjectMapper objectMapper = new ObjectMapper();
        Map<String, Object> payload = new HashMap<>();

        Map<String, Object> postContent = new HashMap<>();
        postContent.put("title", title);
        postContent.put("content", List.of(List.of(
                Map.of("tag", "text", "text", prompt),
                Map.of("tag", "a", "text", "请查看", "href", content),
                Map.of("tag", "at", "user_id", userId)
        )));

        Map<String, Object> zhCn = Map.of("zh_cn", postContent);
        Map<String, Object> post = Map.of("post", zhCn);
        payload.put("msg_type", "post");
        payload.put("content", post);

        String jsonPayload = objectMapper.writeValueAsString(payload);
        sendRequest(jsonPayload);
    }

    /**
     * 发送邮件消息
     *
     * @param larkBotSendDTO 消息参数
     */
//    @Override
//    public void sendEmailMessage(LarkBotSendDTO larkBotSendDTO) {
//        SimpleMailMessage message = new SimpleMailMessage();
//        message.setFrom("2978073348@qq.com");
//        message.setTo("18338616957@163.com");
//        message.setSubject("[系统告警] 任务执行失败: " + larkBotSendDTO.getPrompt());
//
//        String text = String.format(
//                "任务名称: %s\n\n" +
//                        "错误信息: %s\n\n" +
//                        "发生时间: %s\n\n" +
//                        "请及时处理！",
//                larkBotSendDTO.getTitle(), larkBotSendDTO.getContent(), new java.util.Date()
//        );
//
//        message.setText(text);
//        mailSender.send(message);
//    }
}
