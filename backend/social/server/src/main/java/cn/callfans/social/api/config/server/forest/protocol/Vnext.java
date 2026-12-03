package cn.callfans.social.api.config.server.forest.protocol;

import lombok.*;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.util.List;

/**
 * 服务器节点信息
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
public class Vnext implements Serializable {
    private static final long serialVersionUID = 1L;
    
    /**
     * 服务器地址
     */
    private String address;
    
    /**
     * 端口号
     */
    private Integer port;
    
    /**
     * 用户列表
     */
    private List<User> users;
}
