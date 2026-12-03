package cn.callfans.social.api.config.api.vo.app;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 应用类型实体
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ApplicationTypeVO extends BaseDO {
    /**
     * 应用类型id
     */
    private String id;
    /**
     * 应用清单
     */
    private String applicationType;
    /**
     * 任务类型
     */
    private MobileTaskCategory programCategory;

    private Integer systemConfig;
    /**
     * logo路径
     */
    private String logoPath;
    /**
     * 应用管理id
     */
    private Long applicationManagementId;
    /**
     * 业务场景（多选，后端枚举 PROJECT_BUSINESS 编码；历史数据为「直播间运营」）
     */
    private List<String> bizTypes;
}
