package cn.callfans.social.api.config.api.dto.network;

import lombok.Data;

import java.util.List;

@Data
public class MobileNetworkDownloadDTO {
    /**
     * id集合
     */
    private List<String> ids;
}
