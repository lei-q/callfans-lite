package cn.callfans.admin.mobile.controller.device.resp;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

/**
 *
 */
@Data
public class UpdateMobileExResp extends BaseEntity {

    /**
     *成功数量
     */
    private Integer succes = 0;

    /**
     *失败数量
     */
    private Integer failed = 0;
}
