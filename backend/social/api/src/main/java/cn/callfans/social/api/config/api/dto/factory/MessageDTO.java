package cn.callfans.social.api.config.api.dto.factory;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
@Data
@AllArgsConstructor
@NoArgsConstructor
public class MessageDTO {
    private String title;
    private String content;
    private String prompt;
    private String recipient; // 接收者ID或"all"
}
