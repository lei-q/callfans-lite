package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;

/**
 * 矩阵总览"保留视图"使用的轻量 {id, name} 对。
 * <p>用于把"按 ID 存"的筛选项(如 chipId / appId / suiteIds / accountTags)
 * 在视图回显时携带对应名称,方便前端展示。
 *
 * @author lja
 * @since 2026-09-14
 */
@Data
@Accessors(chain = true)
public class NamedOptionVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 业务主键(字符串,防 JS 长整数丢精度;原样来自筛选项) */
    private String id;

    /** 对应名称(查不到时为 null,不伪造空串避免误判) */
    private String name;
}