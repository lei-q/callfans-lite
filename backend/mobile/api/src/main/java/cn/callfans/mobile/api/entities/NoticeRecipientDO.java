package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.mobile.api.serializer.LongAsStringSerializer;
import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;

/**
 * 站内通知中心-收件人。
 * 一条通知可以有多个收件人，已读/忽略/角标/可见对象均按人保存。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("mobile_notice_recipient")
public class NoticeRecipientDO extends BaseDO {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    @JSONField(serializeUsing = LongAsStringSerializer.class)
    private Long id;

    @JSONField(serializeUsing = LongAsStringSerializer.class)
    private Long noticeId;

    private String userId;

    private Integer readFlag;

    private Integer deliveredFlag;

    private Integer ignoredFlag;

    /** 该用户是否计入角标 */
    private Integer badgeFlag;

    /** 批次按权限拆分后的可见对象 JSON 数组 */
    private String visibleBizIds;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}