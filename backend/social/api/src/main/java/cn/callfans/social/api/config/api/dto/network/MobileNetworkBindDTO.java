package cn.callfans.social.api.config.api.dto.network;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

@Data
public class MobileNetworkBindDTO {
    /**
     * 主键ID
     */
    private String id;

    /**
     * 节点信息集合
     */
    private List<PhoneInfo> phones;


    @EqualsAndHashCode(callSuper = true)
    @Data
    public static class PhoneInfo extends BaseDO {
        /**
         * 节点id
         */
        private String phoneId;
        /**
         * 节点地址
         */
        private String phoneIp;
    }
}
