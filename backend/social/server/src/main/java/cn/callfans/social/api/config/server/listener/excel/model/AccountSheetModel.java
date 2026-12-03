package cn.callfans.social.api.config.server.listener.excel.model;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * @描述：账号导入sheet页模板
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月13日 11:09
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
public class AccountSheetModel<T> extends BaseDO {

    private String sheetName;

    private Class<T> headClass;

    private List<T> datas;

    public AccountSheetModel() {}


}
