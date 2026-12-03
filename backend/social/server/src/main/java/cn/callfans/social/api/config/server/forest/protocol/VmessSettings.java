package cn.callfans.social.api.config.server.forest.protocol;

import lombok.*;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.util.List;

/**
 * Vmess设置信息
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
public class VmessSettings implements Serializable {
    private static final long serialVersionUID = 1L;
    
    /**
     * 服务器节点列表
     */
    private List<Vnext> vnext;
}
