package cn.callfans.social.api.config.server.forest.protocol;

import lombok.*;
import lombok.experimental.Accessors;

import java.io.Serializable;

/**
 * 流设置信息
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
public class StreamSettings implements Serializable {
    private static final long serialVersionUID = 1L;
    
    /**
     * 网络类型
     */
    private String network;
    
    /**
     * 安全类型
     */
    private String security;

}
