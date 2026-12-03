package cn.callfans.commons.core.domain.entity;

import lombok.Data;

@Data
public class SysUserNum {
    /**
     * 用户数总数
     */
    private String userTotalNum;

    /**
     * 已使用的用户数
     */
    private String userUsedNum;
}
