package cn.callfans.social.api.config.api.dto.appllication;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 应用实体
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ApplicationDTO extends BaseDO {
    /**
     * 应用管理id
     */
    private Long id;
    /**
     * 应用管理id（兼容旧调用：id 为空时等价于 id）
     */
    private Long appId;
    /**
     * 应用管理id集合（用于按多个应用管理id查询并分组返回的场景）
     */
    private List<Long> ids;
    /**
     * 应用状态
     */
    private Integer applicationStatus;
    /**
     * 是否展示任务
     */
    private Integer systemConfig;
    /**
     * 任务类型
     */
    private MobileTaskCategory programCategory;
    /**
     * 业务场景筛选（多选，取值来自后端枚举 PROJECT_BUSINESS 的编码）；不传或为空则不过滤，传多个取并集
     */
    private List<String> bizTypes;

}
