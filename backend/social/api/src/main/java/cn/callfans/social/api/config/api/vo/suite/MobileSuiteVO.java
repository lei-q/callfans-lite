package cn.callfans.social.api.config.api.vo.suite;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

@Data
public class MobileSuiteVO extends BaseDO {
    /**
     * 分组编号
     */
    private String id;
    /**
     * 分组序号
     */
    private String suiteIdx;
    /**
     * 分组名称
     */
    private String suiteName;
    /**
     * 分组描述
     */
    private String suiteDesc;
    /**
     * 设备数量
     */
    private String amount;
}
