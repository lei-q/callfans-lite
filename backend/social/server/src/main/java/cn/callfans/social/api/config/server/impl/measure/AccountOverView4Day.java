package cn.callfans.social.api.config.server.impl.measure;

import cn.callfans.social.api.config.api.enums.AccountDateEnum;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointDTO;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.MeasurePointDataRepository;
import cn.callfans.social.api.config.api.repository.MeasurePointRepository;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.MeasurePoint;
import cn.callfans.social.api.config.api.entities.MeasurePointData;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Component
public class AccountOverView4Day extends AccountOverView {

    @Resource
    private MeasurePointDataRepository measurePointDataRepository;

    @Resource
    private MeasurePointRepository measurePointRepository;

    @Resource
    private AccountRepository accountRepository;

    private Set<String> pointKeys;

    public Set<String> getPointKeys() {
        return this.pointKeys;
    }

    public AccountOverView4Day() {
        this.periodRange = AccountDateEnum.DAY.getPeriod();
    }

    private static final String INS_APP_ID = "1876806174763102210";

    @Override
    public Map<String, Map<String, Integer>> statisticsIncrement(MeasurePointDTO measurePointDTO) {
        Map<String, Map<String, Integer>> stringMapMap = selectIncrement(measurePointDTO);
        return completeDataIncrement(stringMapMap, measurePointDTO);
    }

    @Override
    public Map<String, Map<String, Integer>> statisticsTotal(MeasurePointDTO measurePointDTO) {
        Map<String, Map<String, Integer>> stringMapMap = accumulateData(measurePointDTO);
        Map<String, Map<String, Integer>> stringMapMap1 = completeDataTotal(stringMapMap, measurePointDTO);
        return stringMapMap1;
    }

    private Map<String, Map<String, Integer>> selectIncrement(MeasurePointDTO measurePointDTO) {

        List<Account> accounts = accountRepository.list(new LambdaQueryWrapper<Account>().in(Account::getId, measurePointDTO.getAccountIds()));
        if (CollUtil.isEmpty(accounts)) {
            return getZeroDataResult(measurePointDTO.getAccountDateEnum());
        }

        List<MeasurePoint> measurePoints = measurePointRepository.getService().list(new LambdaQueryWrapper<MeasurePoint>().in(MeasurePoint::getAppId, accounts.stream().map(Account::getAppId).toList()));
        if (CollUtil.isEmpty(measurePoints)) {
            return getZeroDataResult(measurePointDTO.getAccountDateEnum());
        }

        ChronoUnit unit = AccountDateEnum.DAY.getUnit();
        String format = AccountDateEnum.DAY.getFormat_type();
        LocalDate today = LocalDate.now();
        LocalDate preDay = today.minusDays(AccountDateEnum.DAY.getPeriod());

        // 查询历史数据，筛选出指定账号 ID 且在统计日期范围内的数据
        List<MeasurePointData> history = measurePointDataRepository.list(
                new LambdaQueryWrapper<MeasurePointData>()
                        .in(MeasurePointData::getAccountId, measurePointDTO.getAccountIds())
//                        .between(MeasurePointData::getStatisticalDate, preDay, today)
                        .in(MeasurePointData::getPoint, measurePoints.stream().map(MeasurePoint::getPoint).toList())
        );
        // 如果 history 为空，直接返回初始化结果
        if (history.isEmpty()) {
            return getZeroDataResult(measurePointDTO.getAccountDateEnum());
        }

        pointKeys = history.stream().map(MeasurePointData::getPoint).collect(Collectors.toSet());

        // 构建历史数据映射，按测点分组，每个测点下按日期存储数据
        Map<String, Map<String, Integer>> historyMap = history.stream().collect(Collectors.groupingBy(
                measurePointData -> {
                    String formatType = AccountDateEnum.DAY.getFormat_type();
                    String pattern = formatType != null ? formatType : "yyyy-MM-dd"; // 使用默认格式
                    DateTimeFormatter formatter = DateTimeFormatter.ofPattern(pattern);
                    return StrUtil.format("{}-{}",
                            measurePointData.getAccountId(),
                            measurePointData.getStatisticalDate().format(formatter)
                    );
                },
                TreeMap::new,
                Collectors.collectingAndThen(
                        Collectors.toList(),
                        list -> list.stream().collect(Collectors.toMap(
                                MeasurePointData::getPoint,
                                MeasurePointData::getPointValue,
                                Math::max
                        ))
                )
        ));
        // 查询条件之外的一组数据
        Map<Long, Map<String, Integer>> otherMap = measurePointDataRepository.list(
                new LambdaQueryWrapper<MeasurePointData>()
                        .in(MeasurePointData::getAccountId, measurePointDTO.getAccountIds())
                        .in(MeasurePointData::getPoint, measurePoints.stream().map(MeasurePoint::getPoint).toList())
                        .lt(MeasurePointData::getStatisticalDate, preDay)
                        .last(StrUtil.format("limit {}", Math.multiplyExact(pointKeys.size(), measurePointDTO.getAccountIds().size())))

        ).stream().collect(Collectors.groupingBy(
                // 按账号分组，
                MeasurePointData::getAccountId,
                Collectors.collectingAndThen(
                        Collectors.toList(),
                        // Math::max 重复的就取数值最大的（TODO 如果计算结果有差异，则取日期最大的）
                        list -> list.stream().collect(Collectors.toMap(MeasurePointData::getPoint, MeasurePointData::getPointValue, Math::max))
                )));

        // 收集结果
        Map<String, Map<String, Integer>> result = new HashMap<>();

        historyMap.entrySet().stream()
                // 两两计算，求差值
                .map(entry -> {
                    if (historyMap.size() == 1) {
                        // 只有一组数据，直接返回
                        result.put(entry.getKey(), entry.getValue());
                    }
                    return entry;
                })
                .reduce((first, second) -> {

                    Map<String, Integer> firstValue = first.getValue();
                    if (!result.containsKey(first.getKey())) {
                        // 如果结果集里没有包含第一个数据，则尝试结合其他数据计算
                        tryExtract(first.getKey(), otherMap, result, pointKeys, firstValue);
                    }

                    Map<String, Integer> secondValue = second.getValue();

                    if (StrUtil.equals(StrUtil.subBefore(first.getKey(), StrUtil.DASHED, false), StrUtil.subBefore(second.getKey(), StrUtil.DASHED, false))) {
                        // 相邻且同账号的一对数据进行求差计算
                        result.put(second.getKey(), pointKeys.stream()
                                .filter(point -> !"active".equals(point)) //"active"
                                .collect(Collectors.toMap(
                                        point -> point,
                                        point -> {
                                            Integer secondVal = secondValue.get(point);
                                            Integer firstVal = firstValue.get(point);
                                            // 提供默认值 0，避免 null
                                            int diff = Math.subtractExact(
                                                    secondVal != null ? secondVal : 0,
                                                    firstVal != null ? firstVal : 0
                                            );
                                            return Math.max(diff, 0); // 确保结果非负
                                        },
                                        Math::max
                                ))
                        );

                        // 确保"active" 的值被返回，即使它们没有被计算
                        if (secondValue.containsKey("active")) {
                            result.get(second.getKey()).put("active", secondValue.get("active"));
                        }
                    } else {
                        // 不同账号但相邻的数据不可以直接计算差值，尝试结合其他数据计算
                        tryExtract(second.getKey(), otherMap, result, pointKeys, secondValue);
                    }

                    // 直接返回原值
                    return second;
                });

        // 按日期分组求和
        TreeMap<String, Map<String, Integer>> collect = result.entrySet().stream().collect(Collectors.groupingBy(
                entry -> StrUtil.subAfter(entry.getKey(), StrUtil.DASHED, false),
                TreeMap::new,
                Collectors.collectingAndThen(
                        Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue),
                        list -> list.values().stream().reduce((first, second) -> {
                            for (String pointKey : pointKeys) {
                                second.put(pointKey, Math.addExact(
                                        first.getOrDefault(pointKey, 0),
                                        second.getOrDefault(pointKey, 0)
                                ));
                            }
                            return second;
                        }).orElse(new HashMap<>())
                )
        ));
        return collect;

    }


    /**
     * 账号年月日数据统计
     *
     * @param measurePointDTO 查询条件
     * @return 结果
     */
    public Map<String, Map<String, Integer>> accumulateData(MeasurePointDTO measurePointDTO) {
        ChronoUnit unit = AccountDateEnum.DAY.getUnit();
        String format = AccountDateEnum.DAY.getFormat_type();
        LocalDate yesterday = LocalDate.now().minusDays(1);
        LocalDate startDate = yesterday.minus(periodRange - 1, unit);

        // 获取所有账号
        List<Account> allAccounts = accountRepository.getService().listByIds(measurePointDTO.getAccountIds());

        // 筛选出 INS 账号
        List<Account> insAccounts = allAccounts.stream()
                .filter(item -> INS_APP_ID.equals(item.getAppId().toString()))
                .toList();

        // 筛选出非 INS 账号
        List<Account> nonInsAccounts = allAccounts.stream()
                .filter(item -> !INS_APP_ID.equals(item.getAppId().toString()))
                .toList();

        // 查询 INS 账号的测点数据（不过滤 posts）
        List<MeasurePointData> insHistory = new ArrayList<>();
        if (CollUtil.isNotEmpty(insAccounts)) {
            insHistory = measurePointDataRepository.list(
                    new LambdaQueryWrapper<MeasurePointData>()
                            .in(MeasurePointData::getAccountId, insAccounts.stream().map(Account::getId).toList())
                            .ne(MeasurePointData::getPoint, "active") // 排除 active
                            .orderByAsc(MeasurePointData::getAccountId)
                            .orderByAsc(MeasurePointData::getStatisticalDate)
    );
        }

        // 查询非 INS 账号的测点数据（过滤掉 active 和 posts）
        List<MeasurePointData> nonInsHistory = new ArrayList<>();
        if (CollUtil.isNotEmpty(nonInsAccounts)) {
            nonInsHistory = measurePointDataRepository.list(
                    new LambdaQueryWrapper<MeasurePointData>()
                            .in(MeasurePointData::getAccountId, nonInsAccounts.stream().map(Account::getId).toList())
                            .ne(MeasurePointData::getPoint, "active") // 排除 active
                            .ne(MeasurePointData::getPoint, "posts")  // 排除非 INS 的 posts
                            .orderByAsc(MeasurePointData::getAccountId)
                            .orderByAsc(MeasurePointData::getStatisticalDate));
        }

        // 合并结果
        List<MeasurePointData> history = new ArrayList<>();
        history.addAll(nonInsHistory);
        history.addAll(insHistory);


        if (history.isEmpty()) {
            return getZeroDataResult(measurePointDTO.getAccountDateEnum());
        }

        Set<String> pointKeys = history.stream()
                .map(MeasurePointData::getPoint)
                .collect(Collectors.toSet());

        // 查询每个账号在startDate之前的最新数据
        List<MeasurePointData> preStartData = measurePointDataRepository.list(
                new LambdaQueryWrapper<MeasurePointData>()
                        .in(MeasurePointData::getAccountId, measurePointDTO.getAccountIds())
                        .lt(MeasurePointData::getStatisticalDate, startDate)
                        .orderByDesc(MeasurePointData::getStatisticalDate)
        );

        Map<Long, Map<String, Integer>> initialDataMap = preStartData.stream()
                .collect(Collectors.groupingBy(
                        MeasurePointData::getAccountId,
                        Collectors.toMap(
                                MeasurePointData::getPoint,
                                MeasurePointData::getPointValue,
                                (v1, v2) -> v1
                        )
                ));

        Map<String, Map<LocalDate, Map<String, Integer>>> accountDateDataMap = history.stream()
                .collect(Collectors.groupingBy(
                        data -> String.valueOf(data.getAccountId()),
                        Collectors.groupingBy(
                                MeasurePointData::getStatisticalDate,
                                Collectors.toMap(
                                        MeasurePointData::getPoint,
                                        MeasurePointData::getPointValue,
                                        Math::max
                                )
                        )
                ));

        Map<String, Map<String, Integer>> result = new TreeMap<>();

        // 从history中找到开始日期
        startDate = accountDateDataMap.values().stream()
                .flatMap(dateDataMap -> dateDataMap.keySet().stream())
                .min(LocalDate::compareTo)
                .orElse(LocalDate.now());


        for (String accountId : measurePointDTO.getAccountIds()) {
            String accountKey = String.valueOf(accountId);
            Map<LocalDate, Map<String, Integer>> dateDataMap = accountDateDataMap.getOrDefault(accountKey, Collections.emptyMap());

            // 如果该账号没有任何数据，则使用初始数据并填充默认值
            if (dateDataMap.isEmpty()) {
                Map<String, Integer> initialData = initialDataMap.getOrDefault(Long.valueOf(accountId), new HashMap<>());
                pointKeys.forEach(point -> initialData.putIfAbsent(point, 0));
                LocalDate current = startDate;
                while (!current.isAfter(yesterday)) {
                    String dateKey = current.format(DateTimeFormatter.ofPattern(format));
                    String compositeKey = accountKey + "-" + dateKey;
                    result.put(compositeKey, new HashMap<>(initialData));
                    current = current.plusDays(1);
                }
                continue;
            }

            // 获取该账号的起始和结束日期
            LocalDate accountStartDate = dateDataMap.keySet().stream().min(LocalDate::compareTo).orElse(null);
            LocalDate accountEndDate = dateDataMap.keySet().stream().max(LocalDate::compareTo).orElse(null);

            if (accountStartDate == null || accountEndDate == null) {
                continue;
            }

            // 定义整个补全的时间范围为 [startDate, yesterday]
            LocalDate current = accountStartDate;
            LocalDate end = yesterday;

            Map<String, Integer> lastValidData = new HashMap<>();

            // 先加载初始值
            Map<String, Integer> initialData = initialDataMap.getOrDefault(Long.valueOf(accountId), new HashMap<>());
            pointKeys.forEach(point -> initialData.putIfAbsent(point, 0));
            lastValidData.putAll(initialData);

            while (!current.isAfter(end)) {
                String dateKey = current.format(DateTimeFormatter.ofPattern(format));
                String compositeKey = accountKey + "-" + dateKey;

                Map<String, Integer> currentData = dateDataMap.get(current);
                if (currentData != null) {
                    // 有真实数据，更新 lastValidData
                    lastValidData.clear();
                    lastValidData.putAll(currentData);
                    result.put(compositeKey, new HashMap<>(currentData));
                } else {
                    // 没有真实数据，使用 lastValidData
                    result.put(compositeKey, new HashMap<>(lastValidData));
                }

                current = current.plusDays(1);
            }
        }


        // 按日期聚合所有账号数据
        TreeMap<String, Map<String, Integer>> collect = result.entrySet().stream()
                .collect(Collectors.groupingBy(
                        entry -> entry.getKey().split("-")[1],
                        TreeMap::new,
                        Collectors.collectingAndThen(
                                Collectors.toList(),
                                entries -> {
                                    Map<String, Integer> merged = new HashMap<>();
                                    entries.forEach(entry ->
                                            entry.getValue().forEach((point, value) ->
                                                    merged.merge(point, value, Integer::sum)
                                            )
                                    );
                                    return merged;
                                }
                        )
                ));
        return collect;
    }


    private Map<String, Map<String, Integer>> completeDataTotal(
            Map<String, Map<String, Integer>> input, MeasurePointDTO measurePointDTO) {

        // 判断input的值是否是空
        for (Map.Entry<String, Map<String, Integer>> stringMapEntry : input.entrySet()) {
            if (stringMapEntry.getValue().isEmpty()) {
                return getZeroDataResult(AccountDateEnum.DAY);
            }
        }

        // 获取当前时间的前一天
        LocalDate now = LocalDate.now().minusDays(1);

        // 根据 AccountDateEnum 动态生成时间范围
        List<LocalDate> requiredDays = new ArrayList<>();

        if (measurePointDTO.getAccountDateEnum() == AccountDateEnum.DAY) {
            // 按天统计：最近30天
            requiredDays = IntStream.rangeClosed(0, 29)
                    .mapToObj(now::minusDays)
                    .sorted()
                    .toList();
        } else if (measurePointDTO.getAccountDateEnum() == AccountDateEnum.MONTH) {
            // 按月统计：最近12个月的所有日期
            requiredDays = StreamUtils.dateRangeStream(now.minusMonths(11).withDayOfMonth(1), now.withDayOfMonth(1).plusMonths(1).minusDays(1))
                    .toList();
        } else if (measurePointDTO.getAccountDateEnum() == AccountDateEnum.YEAR) {
            // 按年统计：最近2年的所有日期
            requiredDays = StreamUtils.dateRangeStream(now.minusYears(1).withDayOfYear(1), now.withDayOfYear(1).plusYears(1).minusDays(1))
                    .toList();
        }

        // 收集所有可能的指标字段
        Set<String> allMetrics = input.values().stream()
                .flatMap(m -> m.keySet().stream())
                .collect(Collectors.toSet());

        // 将输入数据按日期排序
        Map<LocalDate, Map<String, Integer>> sortedInput = new TreeMap<>();
        input.forEach((dateStr, data) -> {
            LocalDate date = LocalDate.parse(dateStr, DateTimeFormatter.ofPattern(AccountDateEnum.DAY.getFormat_type()));
            sortedInput.put(date, data);
        });

        Map<String, Map<String, Integer>> result = new LinkedHashMap<>();

        for (LocalDate md : requiredDays) {
            String key = md.format(DateTimeFormatter.ofPattern(AccountDateEnum.DAY.getFormat_type()));
            Map<String, Integer> data = input.get(key);

            if (data == null) {
                // 向前查找最近的有效数据
                LocalDate checkDate = md.minusDays(1);
                while (checkDate.isAfter(now.minusDays(AccountDateEnum.DAY.getPeriod()))) {
                    String checkKey = checkDate.format(DateTimeFormatter.ofPattern(AccountDateEnum.DAY.getFormat_type()));
                    if (input.containsKey(checkKey)) {
                        data = input.get(checkKey);
                        break;
                    }
                    checkDate = checkDate.minusDays(1);
                }
                // 如果没找到，使用createEmptyMetrics创建空数据
                data = data != null ? completeMetrics(data, allMetrics) : createEmptyMetrics(allMetrics);
            } else {
                data = completeMetrics(data, allMetrics);
            }

            result.put(key, data);
        }

        return result;
    }

    private Map<String, Map<String, Integer>> completeDataIncrement(
            Map<String, Map<String, Integer>> input,
            MeasurePointDTO measurePointDTO) {

        // 获取当前时间基准点（昨天）
        LocalDate now = LocalDate.now().minusDays(1);

        // 根据 AccountDateEnum 动态生成时间范围
        List<LocalDate> requiredDays = new ArrayList<>();

        if (measurePointDTO.getAccountDateEnum() == AccountDateEnum.DAY) {
            // 按天统计：最近30天
            requiredDays = IntStream.rangeClosed(0, 29)
                    .mapToObj(now::minusDays)
                    .sorted()
                    .toList();
        } else if (measurePointDTO.getAccountDateEnum() == AccountDateEnum.MONTH) {
            // 按月统计：最近12个月的所有日期
            requiredDays = StreamUtils.dateRangeStream(now.minusMonths(11).withDayOfMonth(1), now.withDayOfMonth(1).plusMonths(1).minusDays(1))
                    .toList();
        } else if (measurePointDTO.getAccountDateEnum() == AccountDateEnum.YEAR) {
            // 按年统计：最近2年的所有日期
            requiredDays = StreamUtils.dateRangeStream(now.minusYears(1).withDayOfYear(1), now.withDayOfYear(1).plusYears(1).minusDays(1))
                    .toList();
        }

        // 收集所有指标字段
        Set<String> allMetrics = input.values().stream()
                .flatMap(m -> m.keySet().stream())
                .collect(Collectors.toSet());

        // 构建结果
        return requiredDays.stream()
                .collect(LinkedHashMap::new,
                        (map, date) -> {
                            String formatType = AccountDateEnum.DAY.getFormat_type();
                            if (formatType == null || formatType.trim().isEmpty()) {
                                // 记录日志或者使用默认值
                                formatType = "yyyy/MM/dd";
                            }
                            String key = date.format(DateTimeFormatter.ofPattern(formatType));
                            Map<String, Integer> data = Optional.ofNullable(input.get(key))
                                    .map(existing -> completeMetrics(existing, allMetrics))
                                    .orElseGet(() -> createEmptyMetrics(allMetrics));
                            map.put(key, data);
                        },
                        LinkedHashMap::putAll);
    }


    /**
     * 尝试加入其他数据计算
     *
     * @param mixKey
     * @param collectOther
     * @param result
     * @param allPointKeys
     * @param value
     */
    private void tryExtract(String mixKey, Map<Long, Map<String, Integer>> collectOther, Map<String, Map<String, Integer>> result, Set<String> allPointKeys, Map<String, Integer> value) {
        if (CollUtil.isNotEmpty(collectOther)) {
            String accountId = StrUtil.subBefore(mixKey, StrUtil.DASHED, false);
            result.put(mixKey, allPointKeys.stream().collect(Collectors.toMap(
                    point -> point,
                    point -> {
                        Map<String, Integer> accountData = collectOther.get(accountId);
                        int valuePoint = value.getOrDefault(point, 0); // 默认为 0
                        if (CollUtil.isNotEmpty(accountData)) {
                            int accountDataPoint = accountData.getOrDefault(point, 0); // 默认为 0
                            return Math.max(Math.subtractExact(valuePoint, accountDataPoint), 0);
                        }
                        return valuePoint;
                    },
                    Math::max)));

        } else {
            result.put(mixKey, value);
        }
    }

}
