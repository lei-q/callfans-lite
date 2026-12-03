package cn.callfans.social.api.config.api.dto.ai;

import lombok.Data;

import java.util.List;

@Data
public class AiPluginShelveDTO {
    /**
     * ai插件id集合
     */
    private List<String> ids;
}
