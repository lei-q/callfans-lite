package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.Getter;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 云机设置位置的结果。
 * <p>
 * 平台是异步任务，这里只同步受理结果：
 * {@code accepted} 是已受理的云机编号 → 任务编号，{@code rejected} 是未受理的云机编号 → 原因。
 *
 * @author everyBody
 */
@Getter
public class CloudLocationOutcome {

    /**
     * 已受理的云机编号 → 平台任务编号
     */
    private final Map<String, String> accepted;

    /**
     * 未受理的云机编号 → 原因
     */
    private final Map<String, String> rejected;

    public CloudLocationOutcome(Map<String, String> accepted, Map<String, String> rejected) {
        this.accepted = accepted == null ? Collections.emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(accepted));
        this.rejected = rejected == null ? Collections.emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(rejected));
    }

    /**
     * 某台云机是否已被平台受理。
     *
     * @param phoneCode 云机编号
     * @return 已受理返回 true
     */
    public boolean isAccepted(String phoneCode) {
        return accepted.containsKey(phoneCode);
    }

    /**
     * 某台云机未被受理的原因。
     *
     * @param phoneCode 云机编号
     * @return 原因；已受理时返回 null
     */
    public String rejectReason(String phoneCode) {
        return rejected.get(phoneCode);
    }
}
