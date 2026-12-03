package cn.callfans.social.api.config.api.vo.schedule;

import cn.callfans.social.api.config.api.enums.ScheduleBatchFailCode;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量修改日程执行时间结果 VO（REQ-2609-113）。
 * <p>
 * 批量接口采用"部分成功"策略：单条失败不阻断其他日程，失败明细逐条返回。
 *
 * @author lay
 * @since 2026-09-10
 */
@Data
public class ScheduleBatchUpdateTimeVO {

    /**
     * 本次提交的日程总数
     */
    private Integer total;

    /**
     * 成功修改的日程数量
     */
    private Integer successCount;

    /**
     * 失败明细
     */
    private List<Failure> failures = new ArrayList<>();

    public ScheduleBatchUpdateTimeVO(Integer total) {
        this.total = total;
        this.successCount = 0;
    }

    /**
     * 记录一条成功
     */
    public void addSuccess() {
        this.successCount++;
    }

    /**
     * 记录一条失败
     *
     * @param scheduleId 日程 ID
     * @param code       失败码
     * @param message    失败原因
     */
    public void addFailure(String scheduleId, ScheduleBatchFailCode code, String message) {
        this.failures.add(new Failure(scheduleId, code.name(), message));
    }

    /**
     * 单条失败明细
     */
    @Data
    public static class Failure {

        /**
         * 日程 ID
         */
        private String scheduleId;

        /**
         * 失败码（ScheduleBatchFailCode 枚举名）
         */
        private String code;

        /**
         * 失败原因
         */
        private String message;

        public Failure(String scheduleId, String code, String message) {
            this.scheduleId = scheduleId;
            this.code = code;
            this.message = message;
        }
    }
}
