package cn.callfans.social.api.config.server.impl.measure;

import cn.callfans.social.api.config.api.enums.AccountDateEnum;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointDTO;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Component
public class AccountOverView4Year extends AccountOverView {
    public AccountOverView4Year() {
        this.periodRange = AccountDateEnum.YEAR.getPeriod() * 365;
    }

    private Set<String> pointKeys;

    public Set<String> getPointKeys() {

        return this.pointKeys;
    }

    @Resource
    private AccountOverView4Month accountOverView4Month;

    @Override
    public Map<String, Map<String, Integer>> statisticsIncrement(MeasurePointDTO measurePointDTO) {
        Map<String, Map<String, Integer>> monthData = accountOverView4Month.statisticsIncrement(measurePointDTO,true);
        // 分组求和
        Map<String, Map<String, Integer>> collect = monthData.entrySet().stream()
                .collect(Collectors.groupingBy(
                        entry -> StrUtil.subBefore(entry.getKey(), StrUtil.SLASH, false),
                        Collectors.collectingAndThen(
                                Collectors.toList(),
                                list -> accountOverView4Month.getPointKeys().stream()
                                        .collect(Collectors.toMap(key -> key, key -> list.stream()
                                                        .mapToInt(e -> e.getValue().getOrDefault(key, 0))
                                                        .sum()
                                                )
                                        )
                        )
                ));

        return completeData(collect);
    }

    @Override
    public Map<String, Map<String, Integer>> statisticsTotal(MeasurePointDTO measurePointDTO) {
        Map<String, Map<String, Integer>> monthData = accountOverView4Month.statisticsTotal(measurePointDTO,true);
        pointKeys = accountOverView4Month.getPointKeys();
        Map<String, Map<String, Integer>> collect = monthData.entrySet().stream()
                // 步骤1：按年月分组
                .collect(Collectors.groupingBy(
                        entry -> StrUtil.subBefore(entry.getKey(), StrUtil.SLASH, true),

                        // 步骤2：保留最大日期的记录
                        Collectors.collectingAndThen(
                                Collectors.maxBy(Comparator.comparing(
                                        // 月统计 key 为“2025/03” 自动补充完整“2025/03/01”
                                        e -> parseDate(StrUtil.concat(true, e.getKey(), "/01")))),
                                opt -> opt.orElseThrow().getValue()
                        )
                ));
        Map<String, Map<String, Integer>> stringMapMap = completeData(collect);
        return stringMapMap;

    }


    private Map<String, Map<String, Integer>> completeData(
            Map<String, Map<String, Integer>> input) {

        // 获取当前时间的年月（示例中模拟为2025年4月）
        Year currentYear = Year.from(LocalDate.now());

        // 生成12个月的时间范围（当前月及前11个月）
        List<Year> requiredYears = IntStream.rangeClosed(0, AccountDateEnum.YEAR.getPeriod() - 1)
                .mapToObj(i -> currentYear.minusYears(i))
                .sorted()
                .collect(Collectors.toList());


        // 收集所有可能的指标字段
        Set<String> allMetrics = input.values().stream()
                .flatMap(m -> m.keySet().stream())
                .collect(Collectors.toSet());

        return requiredYears.stream()
                .sorted() // 按时间顺序排序
                .collect(LinkedHashMap::new,
                        (map, year) -> {
                            String key = year.format(DateTimeFormatter.ofPattern(AccountDateEnum.YEAR.getFormat_type()));
                            Map<String, Integer> data = Optional.ofNullable(input.get(key))
                                    .map(existing -> completeMetrics(existing, allMetrics))
                                    .orElseGet(() -> createEmptyMetrics(allMetrics));
                            map.put(key, data);
                        },
                        LinkedHashMap::putAll);
    }


}
