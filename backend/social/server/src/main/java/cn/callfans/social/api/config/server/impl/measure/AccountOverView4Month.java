package cn.callfans.social.api.config.server.impl.measure;

import cn.callfans.social.api.config.api.enums.AccountDateEnum;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointDTO;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Component
public class AccountOverView4Month extends AccountOverView {
    private Set<String> pointKeys;

    public Set<String> getPointKeys() {
        return this.pointKeys;
    }

    public AccountOverView4Month() {
        this.periodRange = AccountDateEnum.MONTH.getPeriod() * 30;
    }

    @Resource
    private AccountOverView4Day accountOverView4Day;

    // 按月查询默认返回12个月
    @Override
    public Map<String, Map<String, Integer>> statisticsIncrement(MeasurePointDTO measurePointDTO) {
        return statisticsIncrement(measurePointDTO, false);
    }

    // 支持外部传入是否按年查询
    public Map<String, Map<String, Integer>> statisticsIncrement(MeasurePointDTO measurePointDTO, boolean isYearly) {
        Map<String, Map<String, Integer>> dayData = accountOverView4Day.statisticsIncrement(measurePointDTO);
        pointKeys = accountOverView4Day.getPointKeys();

        Map<String, Map<String, Integer>> collect = dayData.entrySet().stream()
                .collect(Collectors.groupingBy(
                        entry -> StrUtil.subBefore(entry.getKey(), StrUtil.SLASH, true),
                        Collectors.collectingAndThen(
                                Collectors.toList(),
                                list -> pointKeys.stream()
                                        .collect(Collectors.toMap(
                                                key -> key,
                                                key -> list.stream()
                                                        .mapToInt(e -> e.getValue().getOrDefault(key, 0))
                                                        .sum()
                                        ))
                        )
                ));

        return completeData(collect, isYearly);
    }

    // 按月查询默认返回12个月
    @Override
    public Map<String, Map<String, Integer>> statisticsTotal(MeasurePointDTO measurePointDTO) {
        return statisticsTotal(measurePointDTO, false);
    }

    // 支持外部传入是否按年查询
    public Map<String, Map<String, Integer>> statisticsTotal(MeasurePointDTO measurePointDTO, boolean isYearly) {
        Map<String, Map<String, Integer>> dayData = accountOverView4Day.statisticsTotal(measurePointDTO);
        pointKeys = accountOverView4Day.getPointKeys();

        Map<String, Map<String, Integer>> collect = dayData.entrySet().stream()
                .collect(Collectors.groupingBy(
                        entry -> StrUtil.subBefore(entry.getKey(), StrUtil.SLASH, true),
                        Collectors.collectingAndThen(
                                Collectors.maxBy(Comparator.comparing(e -> parseDate(e.getKey()))),
                                opt -> opt.orElseThrow().getValue()
                        )
                ));

        return completeData(collect, isYearly);
    }

    // 根据 isYearly 动态决定返回12或24个月数据
    private Map<String, Map<String, Integer>> completeData(Map<String, Map<String, Integer>> input, boolean isYearly) {
        YearMonth currentMonth = YearMonth.from(LocalDate.now());

        int monthsToInclude = isYearly ? 24 : 12; // 控制时间窗口

        List<YearMonth> requiredMonths = IntStream.rangeClosed(0, monthsToInclude - 1)
                .mapToObj(i -> currentMonth.minusMonths(i))
                .sorted()
                .collect(Collectors.toList());

        Set<String> allMetrics = input.values().stream()
                .flatMap(m -> m.keySet().stream())
                .collect(Collectors.toSet());

        return requiredMonths.stream()
                .sorted()
                .collect(LinkedHashMap::new,
                        (map, ym) -> {
                            String key = ym.format(DateTimeFormatter.ofPattern(AccountDateEnum.MONTH.getFormat_type()));
                            Map<String, Integer> data = Optional.ofNullable(input.get(key))
                                    .map(existing -> completeMetrics(existing, allMetrics))
                                    .orElseGet(() -> createEmptyMetrics(allMetrics));
                            map.put(key, data);
                        },
                        LinkedHashMap::putAll);
    }
}
