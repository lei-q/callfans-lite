package cn.callfans.mobile.server.impl.forest.client.vo;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

/**
 * @描述：系统信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月15日 10:50
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class SystemInfoVo extends BaseEntity {

    private String NAME;

    private String VERSION;

    private String ID;

    private String PRETTY_NAME;

    private String VERSION_ID;
}
