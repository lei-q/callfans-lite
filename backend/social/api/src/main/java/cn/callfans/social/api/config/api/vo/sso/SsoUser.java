package cn.callfans.social.api.config.api.vo.sso;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年11月11日 10:08
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class SsoUser extends BaseDO {


    /**
     * 用户编号
     */
    private Long userId;
    /**
     * 部门编号
     */
    private Long deptId;
    /**
     * 用户名
     */
    private String userName;
    /**
     * 昵称
     */
    private String nickName;
    /**
     * 手机号码
     */
    private String phonenumber;
}
