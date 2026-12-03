package cn.callfans.social.api.config.api.dto.lark;

import lombok.Data;

@Data
public class LarkBotSendDTO {
    /**
     * 消息标题
     */
    private String title;
    /**
     * 消息内容
     */
    public String content;
    /**
     * 消息接收人 all代表所有人
     */
    private String userId;
    /**
     * 提示语
     */
    private String prompt;
}
