package cn.callfans.admin.mobile.controller.device.resp;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

/**
 *
 */
@Data
public class GetMockOperaResp extends BaseEntity {

    /**
     *主题
     */
    private String deviceTopic;

    /**
     *websocket链接路径
     */
    private String webSocketUrl;
}
