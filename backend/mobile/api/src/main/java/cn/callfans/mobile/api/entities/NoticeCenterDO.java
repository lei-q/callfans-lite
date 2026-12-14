package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.mobile.api.serializer.LongAsStringSerializer;
import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;

/**
 * 站内通知中心-通知主体。
 * 收件人状态在 {@link NoticeRecipientDO}，本表不保存单用户已读/忽略。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("mobile_notice")
public class NoticeCenterDO extends BaseDO {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    @JSONField(serializeUsing = LongAsStringSerializer.class)
    private Long id;

    /** N1..N9 */
    private String noticeType;

    /** 1 打磨期 / 2 上手期 / 3 成熟期 */
    private Integer stage;

    /** RED / AMBER / NEUTRAL */
    private String level;

    /** ACTIVE / RESOLVED / IGNORED */
    private String status;

    private String aggregationKey;

    /**
     * ACTIVE 时等于 aggregationKey，其余为 null；配合唯一索引保证同一时刻只有一条活跃通知。
     * updateStrategy=ALWAYS：resolve 时必须能把该列写成 NULL，否则 RESOLVED 行仍占着唯一键，
     * 下次同 key open 会 DuplicateKey，且按 ACTIVE 回查找不到旧行，N4 等扫描会一直失败。
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String activeFlag;

    private String title;

    private String impactText;

    private String actionText;

    private String bizType;

    /** JSON 数组字符串 */
    private String bizIds;

    private String bizLink;

    /** JSON 对象字符串 */
    private String filterPayload;

    private String reasonCode;

    /** 内部通道专用，客户接口不得返回 */
    private String internalDetail;

    private Integer occurrenceCount;

    private LocalDateTime firstAt;

    private LocalDateTime lastAt;

    private LocalDateTime resolvedAt;

    /** 被批次合并时指向批次通知 */
    private Long mergedIntoId;

    @TableLogic
    private Integer deleted;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}