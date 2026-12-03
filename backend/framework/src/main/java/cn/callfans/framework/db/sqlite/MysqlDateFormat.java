package cn.callfans.framework.db.sqlite;

import java.time.*;
import java.time.format.TextStyle;
import java.time.temporal.ChronoField;
import java.util.Locale;

/** MySQL DATE_FORMAT 的格式符翻译与输入解析（只覆盖常用格式符，其余原样输出）。 */
final class MysqlDateFormat {
    private MysqlDateFormat() { }

    /** 解析 SQLite 里存的时间：'yyyy-MM-dd[ T]HH:mm:ss[.fff]'、'yyyy-MM-dd'，或整数（当作毫秒时间戳）。解析不了返回 null（MySQL 同样返回 NULL）。 */
    static LocalDateTime parse(String text, ZoneId zone) {
        if (text == null) return null;
        String t = text.trim();
        if (t.isEmpty()) return null;
        try {
            if (t.chars().allMatch(Character::isDigit) && t.length() >= 11) {
                return LocalDateTime.ofInstant(Instant.ofEpochMilli(Long.parseLong(t)), zone);
            }
            t = t.replace('T', ' ');
            if (t.length() == 10) return LocalDate.parse(t).atStartOfDay();
            // 去掉时区后缀（如 +08:00 / Z），按本地时间处理
            int z = Math.max(t.indexOf('Z'), t.indexOf('+', 11));
            if (z > 0) t = t.substring(0, z).trim();
            String[] parts = t.split(" ", 2);
            LocalDate d = LocalDate.parse(parts[0]);
            String[] hms = parts[1].split("[:.]");
            int h = Integer.parseInt(hms[0]), m = hms.length > 1 ? Integer.parseInt(hms[1]) : 0, s = hms.length > 2 ? Integer.parseInt(hms[2]) : 0;
            int nano = 0;
            if (hms.length > 3) { String f = (hms[3] + "000000000").substring(0, 9); nano = Integer.parseInt(f); }
            return d.atTime(h, m, s, nano);
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String format(LocalDateTime dt, String fmt) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < fmt.length(); i++) {
            char c = fmt.charAt(i);
            if (c != '%' || i == fmt.length() - 1) { sb.append(c); continue; }
            char f = fmt.charAt(++i);
            switch (f) {
                case 'Y' -> sb.append(String.format("%04d", dt.getYear()));
                case 'y' -> sb.append(String.format("%02d", dt.getYear() % 100));
                case 'm' -> sb.append(String.format("%02d", dt.getMonthValue()));
                case 'c' -> sb.append(dt.getMonthValue());
                case 'd' -> sb.append(String.format("%02d", dt.getDayOfMonth()));
                case 'e' -> sb.append(dt.getDayOfMonth());
                case 'H' -> sb.append(String.format("%02d", dt.getHour()));
                case 'k' -> sb.append(dt.getHour());
                case 'h', 'I' -> sb.append(String.format("%02d", hour12(dt)));
                case 'l' -> sb.append(hour12(dt));
                case 'i' -> sb.append(String.format("%02d", dt.getMinute()));
                case 's', 'S' -> sb.append(String.format("%02d", dt.getSecond()));
                case 'f' -> sb.append(String.format("%06d", dt.get(ChronoField.MICRO_OF_SECOND)));
                case 'p' -> sb.append(dt.getHour() < 12 ? "AM" : "PM");
                case 'T' -> sb.append(String.format("%02d:%02d:%02d", dt.getHour(), dt.getMinute(), dt.getSecond()));
                case 'j' -> sb.append(String.format("%03d", dt.getDayOfYear()));
                case 'M' -> sb.append(dt.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
                case 'b' -> sb.append(dt.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH));
                case 'W' -> sb.append(dt.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
                case 'a' -> sb.append(dt.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH));
                case '%' -> sb.append('%');
                default -> sb.append(f);   // MySQL 对未知格式符也是原样输出该字符
            }
        }
        return sb.toString();
    }

    private static int hour12(LocalDateTime dt) {
        int h = dt.getHour() % 12;
        return h == 0 ? 12 : h;
    }
}
