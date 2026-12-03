package cn.callfans.social.api.config.server.impl.measure;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.stream.Stream;

public class StreamUtils {

    public static Stream<LocalDate> dateRangeStream(LocalDate startInclusive, LocalDate endExclusive) {
        long days = Math.max(0, ChronoUnit.DAYS.between(startInclusive, endExclusive));
        return Stream.iterate(startInclusive, d -> d.plusDays(1))
                     .limit(days + 1); // 包含结束日
    }
}
