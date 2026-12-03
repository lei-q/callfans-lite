package cn.callfans.social.api.config.api.utils;

import cn.callfans.commons.enums.ScheduleType;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/**
 * 循环日程脱离相关的时间计算工具。
 * <p>
 * 期次匹配键（occurrenceKey）采用「截断到日/月」的形式：
 * <ul>
 *     <li>DAY / WEEK：yyyyMMdd</li>
 *     <li>MONTH：yyyyMM</li>
 *     <li>MINUTE：yyyyMMddHHmm</li>
 * </ul>
 * 因为实际触发时间会被 {@code delayTimeRange} 随机延后，所以执行侧需要用触发时间反推所属期次。
 *
 * @author Harman/Kardon
 * @since 2026-11-19
 */
public final class ScheduleDetachUtils {

    private static final DateTimeFormatter DAY_KEY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter MONTH_KEY = DateTimeFormatter.ofPattern("yyyyMM");
    private static final DateTimeFormatter MINUTE_KEY = DateTimeFormatter.ofPattern("yyyyMMddHHmm");

    private ScheduleDetachUtils() {
    }

    /**
     * 是否支持脱离的循环类型（MINUTE / SINGLE 不支持）。
     */
    public static boolean isDetachable(ScheduleType type) {
        return type == ScheduleType.DAY || type == ScheduleType.WEEK || type == ScheduleType.MONTH;
    }

    /**
     * 生成期次匹配键。
     */
    public static String occurrenceKey(ScheduleType type, LocalDateTime occurrence) {
        if (type == null || occurrence == null) {
            return null;
        }
        return switch (type) {
            case DAY, WEEK -> occurrence.format(DAY_KEY);
            case MONTH -> occurrence.format(MONTH_KEY);
            case MINUTE -> occurrence.format(MINUTE_KEY);
            default -> null;
        };
    }

    /**
     * 校验给定时间是否落在循环日程的期次序列上。
     *
     * @param type          日程类型
     * @param executionTime 首期执行时间
     * @param occurrence    待校验的期次时间
     */
    public static boolean isOnSequence(ScheduleType type, LocalDateTime executionTime, LocalDateTime occurrence) {
        if (type == null || executionTime == null || occurrence == null) {
            return false;
        }
        if (!occurrence.toLocalTime().withNano(0).equals(executionTime.toLocalTime().withNano(0))) {
            return false;
        }
        if (occurrence.isBefore(executionTime)) {
            return false;
        }
        return switch (type) {
            case DAY -> true;
            case WEEK -> ChronoUnit.DAYS.between(executionTime.toLocalDate(), occurrence.toLocalDate()) % 7 == 0;
            case MONTH -> {
                long months = ChronoUnit.MONTHS.between(YearMonth.from(executionTime), YearMonth.from(occurrence));
                yield months >= 0 && executionTime.toLocalDate().plusMonths(months).equals(occurrence.toLocalDate());
            }
            default -> false;
        };
    }

    /**
     * 由实际触发时间反推所属期次时间（处理 delay 导致的跨零点/跨月）。
     * <p>
     * 例：每日 23:50 执行、延后 30 分钟，实际触发在次日 00:20，此处会反推回 23:50 这一期。
     *
     * @param type          日程类型
     * @param executionTime 首期执行时间（取其中的时分秒）
     * @param triggerTime   实际触发时间
     */
    public static LocalDateTime resolveOccurrence(ScheduleType type, LocalDateTime executionTime, LocalDateTime triggerTime) {
        if (!isDetachable(type) || executionTime == null || triggerTime == null) {
            return null;
        }
        LocalDateTime occurrence = triggerTime.toLocalDate().atTime(executionTime.toLocalTime());
        if (occurrence.isAfter(triggerTime)) {
            occurrence = occurrence.minusDays(1);
        }
        if (type == ScheduleType.WEEK) {
            int guard = 0;
            while (occurrence.getDayOfWeek() != executionTime.getDayOfWeek() && guard++ < 7) {
                occurrence = occurrence.minusDays(1);
            }
        }
        return occurrence;
    }
}
