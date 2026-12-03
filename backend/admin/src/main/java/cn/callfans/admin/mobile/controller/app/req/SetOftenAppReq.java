package cn.callfans.admin.mobile.controller.app.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 * 设置常用APP
 */
@Data
public class SetOftenAppReq extends BaseEntity {

    /**
     *软件包资源位置ID集合
     */
    @NotEmpty(message = "软件包资源位置ID集合不可为空")
    private List<String> filePathIds;

}
