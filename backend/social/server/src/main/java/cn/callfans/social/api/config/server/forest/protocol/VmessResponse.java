package cn.callfans.social.api.config.server.forest.protocol;

import lombok.*;
import lombok.experimental.Accessors;

import java.io.Serializable;

/**
 * Vmess协议响应实体类
 * 
 * @author Li
 * @date 2026-02-25
 */
@Data
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = false)
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class VmessResponse<T> implements Serializable {
    private static final long serialVersionUID = 1L;
    
    /**
     * 协议类型
     */
    private String protocol;
    
    /**
     * 设置信息
     */
    private VmessSettings settings;
    
    /**
     * 流设置
     */
    private StreamSettings streamSettings;

}
