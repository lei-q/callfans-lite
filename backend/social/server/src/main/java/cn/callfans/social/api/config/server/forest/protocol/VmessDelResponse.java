package cn.callfans.social.api.config.server.forest.protocol;

import lombok.*;
import lombok.experimental.Accessors;

import java.io.Serializable;

@Data
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = false)
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class VmessDelResponse<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 信息
     */
    private String message;

    /**
     * 错误信息
     */
    private String[] errors;

    /**
     * 状态
     */
    private String state;
}
