package cn.callfans.commons.utils;

import cn.callfans.commons.enums.ScheduleType;
import cn.hutool.core.date.LocalDateTimeUtil;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;


/**
 * @描述：cron表达式工具类
 * @創建人： Harman/Kardon
 * @創建時間：2024年12月04日 10:14
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class CronUtils {

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("ss mm HH dd MM ?"); //yyyy

    public enum TimeCycle {
        YEAR, MONTH, WEEK, DAY, HOUR, MINUTE, SECOND
    }

    /**
     * 将LocalDateTime转换为cron表达式的字符串
     * @param dateTime 时间
     * @param format 时间格式
     * @return
     */
    public static String toCronExpression(String dateTime, String format) {
        LocalDateTime localDate = LocalDateTime.parse(dateTime, DateTimeFormatter.ofPattern(format));
        String date = localDate.format(FORMAT);
        return date;
    }

    /**
     * 将LocalDateTime转换为cron表达式的字符串。
     * @param dateTime 要转换的LocalDateTime
     * @return cron表达式
     */

    public static String toCronExpression(LocalDateTime dateTime) {
        String date = dateTime.format(FORMAT);
        return date;
    }

    /**
     * 将LocalDateTime转换为cron表达式的字符串。
     * @param dateTime 要转换的LocalDateTime
     * @return cron表达式
     */

    public static String toCronExpression(LocalDateTime dateTime, ScheduleType scheduleType, Integer toCronExpression_min, int durationTime, int delayMinutes) {
        return switch (scheduleType) {
            case MINUTE -> {
                yield toCronExpression_min(dateTime, TimeCycle.MINUTE, toCronExpression_min + durationTime + delayMinutes);
            }

            case DAY -> toCronExpression(dateTime.plusMinutes(delayMinutes), TimeCycle.DAY);
            case WEEK -> toCronExpression(dateTime.plusMinutes(delayMinutes), TimeCycle.WEEK);
            default -> toCronExpression(dateTime.plusMinutes(delayMinutes));
        };
    }

//    public static String toCronExpression(Date dateTime, ScheduleType scheduleType, Integer toCronExpression_min) {
//        return toCronExpression(dateTime.toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime(), scheduleType, toCronExpression_min);
//    }

    /**
     * 将指定的 LocalDateTime 对象转换为 指定周期的 cron 表达式字符串
     * @param dateTime LocalDateTime 对象
     * @param timeCycle 时间周期枚举值
     * @return cron 表达式字符串
     */
    public static String toCronExpression(LocalDateTime dateTime, TimeCycle timeCycle) {
        return switch (timeCycle) {
            case YEAR -> String.format("%d %d %d %d %d ?", dateTime.getSecond(),
                    dateTime.getMinute(), dateTime.getHour(), dateTime.getDayOfMonth(),
                    dateTime.getMonthValue());
            case MONTH -> String.format("%d %d %d %d * ?", dateTime.getSecond(),
                    dateTime.getMinute(), dateTime.getHour(), dateTime.getDayOfMonth());
            case WEEK -> String.format("%d %d %d ? * %s", dateTime.getSecond(),
                    dateTime.getMinute(), dateTime.getHour(), dayOfWeekShort(dateTime.getDayOfWeek()));
            case DAY -> String.format("%d %d %d * * ?", dateTime.getSecond(),
                    dateTime.getMinute(), dateTime.getHour());
            case HOUR -> String.format("%d %d * * * ?", dateTime.getSecond(),
                    dateTime.getMinute());
            case SECOND -> "0/1 * * * * ?";
            default -> throw new IllegalArgumentException("Unknown time cycle: " + timeCycle);
        };
    }

    /** Spring CronExpression 只认 3 字母星期缩写（MON..SUN），DayOfWeek.toString() 会输出 MONDAY 导致校验失败 */
    static String dayOfWeekShort(DayOfWeek day) {
        return switch (day) {
            case MONDAY -> "MON";
            case TUESDAY -> "TUE";
            case WEDNESDAY -> "WED";
            case THURSDAY -> "THU";
            case FRIDAY -> "FRI";
            case SATURDAY -> "SAT";
            case SUNDAY -> "SUN";
        };
    }

    public static String toCronExpression_min(LocalDateTime dateTime, TimeCycle timeCycle, Integer repeatInterval) {
        return switch (timeCycle) {
            case HOUR -> String.format("%d %d * * * ? *", dateTime.getSecond(), dateTime.getMinute());
            case MINUTE -> {
                while (dateTime.isBefore(LocalDateTime.now())) {
                    // 计算下次有效时间
                    dateTime = dateTime.plusMinutes(repeatInterval);
                }
                yield toCronExpression(dateTime);
            }
            default -> throw new IllegalArgumentException("Unknown time cycle: " + timeCycle);
        };
    }

    public static LocalDateTime getNextExecTime(LocalDateTime dateTime, TimeCycle timeCycle, Integer repeatInterval) {
        return switch (timeCycle) {
            case DAY -> {
                while (dateTime.isBefore(LocalDateTime.now())) {
                    dateTime = dateTime.plusDays(1).plusMinutes(repeatInterval);
                }
                yield dateTime;
            }
            case WEEK -> {
                while (dateTime.isBefore(LocalDateTime.now())) {
                    dateTime = dateTime.plusWeeks(1).plusMinutes(repeatInterval);
                }
                yield dateTime;
            }
            case MINUTE -> {
                while (dateTime.isBefore(LocalDateTime.now())) {
                    dateTime = dateTime.plusMinutes(repeatInterval);
                }
                yield dateTime;
            }
            case MONTH -> {
                while (dateTime.isBefore(LocalDateTime.now())) {
                    dateTime = dateTime.plusMonths(1).plusMinutes(repeatInterval);
                }
                yield dateTime;
            }
            default -> throw new IllegalArgumentException("Unknown time cycle: " + timeCycle);
        };
    }

    public static void main(String[] args) {
        // 指定时间执行
        String now = DateUtils.getNow();
        System.out.println(now);
        System.out.println(LocalDateTimeUtil.now().getDayOfWeek());

        System.out.println(now);
        System.out.println(toCronExpression("2024-12-04 10:20:40", "yyyy-MM-dd HH:mm:ss"));
        System.out.println(toCronExpression(LocalDateTime.now()));
        // 每年（这个月的这一天的这个时间执行一次）
        LocalDateTime dateTime = LocalDateTime.of(2023, 3, 30, 23, 45, 5);
        System.out.println(CronUtils.toCronExpression(dateTime, TimeCycle.YEAR));
        // 每月（这一天的这个时间执行一次）
        System.out.println(CronUtils.toCronExpression(dateTime, TimeCycle.MONTH));
        // 每周（这一天的这个时间执行一次）
        System.out.println(CronUtils.toCronExpression(dateTime, TimeCycle.WEEK));
        // 日（每天的23:53:00执行）
        System.out.println(CronUtils.toCronExpression(dateTime, TimeCycle.DAY));
        // 小时（每小时的53分执行）
        System.out.println(CronUtils.toCronExpression(dateTime, TimeCycle.HOUR));
        // 分钟（每分钟的53秒执行）
//        System.out.println(CronUtils.toCronExpression(dateTime, ScheduleType.MINUTE, 10));
        // 秒（每秒执行一次）
        System.out.println(CronUtils.toCronExpression(dateTime, TimeCycle.SECOND));

        int repeatHour = (int) Math.ceil((double) 120 /60);
        System.out.println(repeatHour);
    }

}
