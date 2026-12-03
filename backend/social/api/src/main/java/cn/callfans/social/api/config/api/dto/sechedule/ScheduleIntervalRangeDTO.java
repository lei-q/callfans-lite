package cn.callfans.social.api.config.api.dto.sechedule;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalTimeDeserializer;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.IOException;
import java.time.LocalTime;

/**
 * 批量操作日程 - 间隔上下限计算入参。
 * <p>
 * 只关心「窗口起止时间 + 执行次数」，与具体账号、时区、开始日期无关，
 * 因为间隔上下限只取决于窗口总分钟数和执行次数。
 *
 * @author lijingao
 */
@Data
public class ScheduleIntervalRangeDTO {

    /**
     * 窗口开始时间，格式 HH:mm
     */
    @NotNull(message = "窗口开始时间不能为空")
    @JsonDeserialize(using = LocalTimeDeserializer.class)
    private LocalTime windowStartTime;

    /**
     * 窗口结束时间，格式 HH:mm；24:00 表示当天结束
     */
    @NotNull(message = "窗口结束时间不能为空")
    @JsonDeserialize(using = EndOfDayLocalTimeDeserializer.class)
    private LocalTime windowEndTime;

    /**
     * 执行次数（窗口内执行的任务数量）
     */
    @NotNull(message = "执行次数不能为空")
    @Min(value = 1, message = "执行次数必须大于0")
    private Integer executeCount;

    /**
     * 宽松的 LocalTime 反序列化：把 "24:00" 视作当天结束（{@link LocalTime#MAX}）。
     * <p>
     * 前端选「24:00」表示窗口一直持续到当天结束，与批量保存日程时保持一致。
     */
    public static class EndOfDayLocalTimeDeserializer extends LocalTimeDeserializer {

        @Override
        public LocalTime deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            String text = p.getValueAsString();
            if (text != null && "24:00".equals(text.trim())) {
                return LocalTime.MAX;
            }
            return super.deserialize(p, ctxt);
        }
    }
}
