package cn.callfans.social.api.config.api.dto.message;

import cn.callfans.social.api.config.api.enums.MessageChannelEnum;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class MessageNotifyDTO {
    /**
     * 消息标题
     */
    private String title;

    /**
     * 消息内容
     */
    private String content;

    /**
     * 跳转链接
     */
    private String url;

    /**
     * 指定消息接收者id
     */
    private String userId;

    /**
     * 消息类型(飞书,钉钉,邮箱等)
     */
    private MessageChannelEnum type;
}
