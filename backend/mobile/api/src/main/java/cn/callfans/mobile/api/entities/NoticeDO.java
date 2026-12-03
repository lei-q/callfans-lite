package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.TableName;

import cn.callfans.commons.enums.CommonStatusEnum;
import cn.callfans.commons.enums.NoticeTypeEnum;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 通知公告表
 */
@TableName("mobile_system_notice")
@Data
@EqualsAndHashCode(callSuper = true)
public class NoticeDO extends BaseDO {

    /**
     * 公告ID
     */
    private Long id;
    /**
     * 公告标题
     */
    private String title;
    /**
     * 公告类型
     *
     * 枚举 {@link NoticeTypeEnum}
     */
    private Integer type;
    /**
     * 公告内容
     */
    private String content;
    /**
     * 公告状态
     *
     * 枚举 {@link CommonStatusEnum}
     */
    private Integer status;

}
