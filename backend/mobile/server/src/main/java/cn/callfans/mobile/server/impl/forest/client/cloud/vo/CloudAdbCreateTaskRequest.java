package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 云机 ADB 会话创建任务请求（OpenAPI schema: PhoneAdbCreateRequest，任务类型 34001）。
 * <p>
 * 平台侧的 ADB 会话创建是<b>异步任务</b>：受理即返回 {@code taskId} + {@code sessionId}，
 * 不等机房把目标端准备好。会话期限从平台保存任务那一刻开始计算。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudAdbCreateTaskRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复
     */
    private List<String> phoneCodes;

    /**
     * 首次连接截止时长（毫秒），平台上限 1 小时；范围 30000～3600000
     */
    private Integer connectDurationMs;

    /**
     * 通道 B 初始时长（毫秒），平台上限 2 天；范围 120000～172800000
     */
    private Integer channelDurationMs;

    /**
     * 是否允许在最后 10% B 窗口中有客户端业务活动时续期
     */
    private Boolean slidingEnabled;
}
