package cn.callfans.social.api.config.api.dto.forest.body;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

import java.util.List;

/**
 * @描述：
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月09日 16:31
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
public class UnusedMobileBody extends BaseDO {

    private String appType;

    private List<String> accounts;
}
