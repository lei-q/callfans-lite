package cn.callfans.social.api.config.api.dto.network;

import lombok.Data;

import java.util.List;

@Data
public class MobileNetworkUnbindDTO {
    /**
     * 主键id
     */
    private  String id;

    /**
     * 关联编号集合
     */
    private List<String> assIds;
}
