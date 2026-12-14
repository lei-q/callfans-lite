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
 * 站内通知中心-上报事件幂等表。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("mobile_notice_event")
public class NoticeEventDO extends BaseDO {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    @JSONField(serializeUsing = LongAsStringSerializer.class)
    private Long id;

    private String eventId;

    private String noticeType;

    /** open / resolve */
    private String phase;

    private String payload;

    private LocalDateTime occurredAt;

    private LocalDateTime createTime;
}