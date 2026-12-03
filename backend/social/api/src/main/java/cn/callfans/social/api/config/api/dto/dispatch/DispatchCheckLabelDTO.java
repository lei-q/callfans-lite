package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

import java.util.List;

@Data
public class DispatchCheckLabelDTO {

    /**
     * 标签ID
     */
    private List<String> tagIds;

    /**
     * 设备id集合
     */
    private List<String> deviceIds;
}
