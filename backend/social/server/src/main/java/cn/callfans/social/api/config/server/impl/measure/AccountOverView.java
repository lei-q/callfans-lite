package cn.callfans.social.api.config.server.impl.measure;

import cn.callfans.social.api.config.api.enums.AccountDateEnum;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointDTO;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public abstract class AccountOverView {
    /**
     * 统计天数
     */
    protected int periodRange;

    /**
     * 增量统计
     *
     * @param measurePointDTO
     * @return
     */
    abstract Map<String, Map<String, Integer>> statisticsIncrement(MeasurePointDTO measurePointDTO);

    /**
     * 总量统计
     *
     * @param measurePointDTO
     * @return
     */
    abstract Map<String, Map<String, Integer>> statisticsTotal(MeasurePointDTO measurePointDTO);

    // 日期格式校验与转换（线程安全）
    protected static LocalDate parseDate(String dateStr, String formatType) {
        return LocalDate.parse(dateStr, DateTimeFormatter.ofPattern(formatType));
    }

    // 日期格式校验与转换（线程安全）
    protected static LocalDate parseDate(String dateStr) {
        return LocalDate.parse(dateStr, DateTimeFormatter.ofPattern(AccountDateEnum.DAY.getFormat_type()));
    }

    // 补全缺失的指标字段
    protected static Map<String, Integer> completeMetrics(
            Map<String, Integer> existing, Set<String> allMetrics) {
        Map<String, Integer> completed = new HashMap<>(existing);
        allMetrics.forEach(metric ->
                completed.putIfAbsent(metric, 0)
        );
        return completed;
    }

    // 创建全零数据模板
    protected static Map<String, Integer> createEmptyMetrics(Set<String> metrics) {
        return metrics.stream()
                .collect(Collectors.toMap(k -> k, v -> 0));
    }

    /**
     * 获取一个包含统计值为0的结果
     *
     * @param accountDateEnum 日期枚举
     * @return 结果
     */
    protected Map<String, Map<String, Integer>> getZeroDataResult(AccountDateEnum accountDateEnum) {
        Map<String, Map<String, Integer>> result = new HashMap<>();
        LocalDate today = LocalDate.now().minusDays(1);

        for (int i = 0; i < accountDateEnum.getPeriod(); i++) {
            LocalDate date = today.minus(i, accountDateEnum.getUnit());
            String dateString = date.format(DateTimeFormatter.ofPattern(accountDateEnum.getFormat_type()));
            Map<String, Integer> dailyResult = new HashMap<>();
//            dailyResult.put("fans", 0);
//            dailyResult.put("likes", 0);
//            dailyResult.put("postViews", 0);
//            dailyResult.put("profileViews", 0);
//            dailyResult.put("comments", 0);
//            dailyResult.put("shares", 0);
            result.put(dateString, dailyResult);
        }
        return result;
    }


}
