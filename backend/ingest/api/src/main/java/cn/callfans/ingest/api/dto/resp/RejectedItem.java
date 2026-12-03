package cn.callfans.ingest.api.dto.resp;

import cn.callfans.ingest.api.enums.RejectReason;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 单条被拒绝的事件明细（契约 §5.3 rejected 数组元素）
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RejectedItem {

    /** 客户端原索引（从 0 开始，用于客户端定位哪条失败） */
    private Integer index;

    /** 事件 ID（部分拒绝原因无法解析出 eventId 时可能为 null） */
    private String eventId;

    /** 拒绝原因枚举 */
    private RejectReason reason;

    /** 可读的人类解释（便于客户端日志） */
    private String detail;
}
