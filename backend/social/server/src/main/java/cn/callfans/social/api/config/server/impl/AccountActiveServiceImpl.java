package cn.callfans.social.api.config.server.impl;




import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.social.api.config.api.enums.AccountDateEnum;
import cn.callfans.social.api.config.api.enums.AccountViewEnum;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.social.api.config.api.dto.account.AccountActiveQueryDTO;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointDTO;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.MeasurePointDataRepository;
import cn.callfans.social.api.config.api.service.measure.PointService;
import cn.callfans.social.api.config.api.vo.AccountActiveVO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.AccountActive;
import cn.callfans.social.api.config.api.entities.MeasurePointData;
import cn.callfans.social.api.config.server.mapper.AccountActiveMapper;
import cn.callfans.social.api.config.api.service.IAccountActiveService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
@DS(DB.CS)

public class AccountActiveServiceImpl extends ServiceImpl<AccountActiveMapper, AccountActive> implements IAccountActiveService {

    @Resource
    private PointService pointService;

    @Resource
    private RedisUtil redisUtil;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private MeasurePointDataRepository measurePointDataRepository;

    /**
     * 根据id查询账号活跃度信息
     *
     * @param accountActiveQueryDTO 账号id
     * @return 结果
     */
    @Override
    public List<AccountActiveVO> findAccountActive(AccountActiveQueryDTO accountActiveQueryDTO) {
        // 构建测点查询参数
        MeasurePointDTO measurePointDTO = new MeasurePointDTO();
        measurePointDTO.setAccountDateEnum(AccountDateEnum.DAY);
        measurePointDTO.setAccountViewEnum(AccountViewEnum.INCREMENT);
        measurePointDTO.setAccountIds(List.of(accountActiveQueryDTO.getAccountId()));

        // 获取账号概览数据（例如粉丝、评论、分享等）
        Map<String, Map<String, Integer>> accountOverView = pointService.findAccountOverView(measurePointDTO);

        // 过滤出最近7天的数据
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy/MM/dd");
        LocalDate sevenDaysAgo = LocalDate.now().minusDays(7);
        LocalDate finalSevenDaysAgo = sevenDaysAgo;
        accountOverView.keySet().removeIf(date -> {
            LocalDate entryDate = LocalDate.parse(date, formatter);
            return entryDate.isBefore(finalSevenDaysAgo);
        });

        // 查询账号基本信息
        Account account = accountRepository.getById(accountActiveQueryDTO.getAccountId());
        if (EmptyUtil.isNullOrEmpty(account)) {
            return Collections.emptyList();
        }

        // 获取当前日期并计算七天前的日期
        LocalDate currentDate = LocalDate.now().minusDays(1);
        sevenDaysAgo = currentDate.minusDays(6);

        // 查询七天内的测点数据
        List<MeasurePointData> measurePointData = measurePointDataRepository.list(
                new LambdaQueryWrapper<MeasurePointData>()
                        .eq(MeasurePointData::getAppId, account.getAppId())
                        .eq(MeasurePointData::getAccountId, accountActiveQueryDTO.getAccountId())
                        .between(MeasurePointData::getStatisticalDate, sevenDaysAgo, currentDate)
                        .orderByAsc(MeasurePointData::getStatisticalDate)
        );

        // 处理 posts 类型数据
        List<MeasurePointData> sortedPostsList = filterAndSortMeasureData(measurePointData, "posts");
        List<Integer> postDiffs = calculateDiffs(sortedPostsList);
        applyDiffValues(sortedPostsList, postDiffs);

        // 处理 flowing 类型数据
        List<MeasurePointData> sortedFlowingList = filterAndSortMeasureData(measurePointData, "flowing");
        List<Integer> flowingDiffs = calculateDiffs(sortedFlowingList);
        applyDiffValues(sortedFlowingList, flowingDiffs);

        // 将测点数据按日期分组
        Map<String, Map<String, Integer>> measurePointDataMap = measurePointData.stream()
                .collect(Collectors.groupingBy(
                        data -> data.getStatisticalDate().format(formatter),
                        Collectors.toMap(
                                MeasurePointData::getPoint,
                                MeasurePointData::getPointValue,
                                (existing, replacement) -> existing,
                                LinkedHashMap::new
                        )
                ));

        // 合并数据
        mergeMeasureDataIntoOverview(accountOverView, measurePointDataMap);

        // 构建返回结果
        List<AccountActiveVO> accountActiveVOList = new ArrayList<>();
        for (Map.Entry<String, Map<String, Integer>> entry : accountOverView.entrySet()) {
            LocalDate entryDate = LocalDate.parse(entry.getKey(), formatter);
            if (!entryDate.isBefore(sevenDaysAgo)) {
                AccountActiveVO accountActiveVO = new AccountActiveVO();
                accountActiveVO.setAccountDate(entry.getKey());
                Map<String, Integer> values = entry.getValue();
                accountActiveVO.setTotalFans(values.getOrDefault("fans", 0));
                accountActiveVO.setTotalComments(values.getOrDefault("comments", 0));
                accountActiveVO.setTotalShare(values.getOrDefault("shares", 0));
                accountActiveVO.setTotalVideoViewing(values.getOrDefault("postViews", 0));
                accountActiveVO.setTotalFollows(values.getOrDefault("flowing", 0));
                accountActiveVO.setTotalPost(values.getOrDefault("posts", 0));
                Integer activeValue = values.get("active");
                accountActiveVO.setTotalActiveTime(activeValue != null ? activeValue : 0);
                accountActiveVO.setTotalLikes(values.getOrDefault("likes", 0));
                accountActiveVOList.add(accountActiveVO);
            }
        }

        return accountActiveVOList;
    }

    // 工具方法：过滤并排序测点数据
    private List<MeasurePointData> filterAndSortMeasureData(List<MeasurePointData> dataList, String pointType) {
        return dataList.stream()
                .filter(data -> pointType.equals(data.getPoint()))
                .sorted(Comparator.comparing(MeasurePointData::getStatisticalDate))
                .toList();
    }

    // 工具方法：计算差值
    private List<Integer> calculateDiffs(List<MeasurePointData> dataList) {
        return IntStream.range(0, dataList.size())
                .mapToObj(i -> {
                    if (i == 0) {
                        return dataList.get(i).getPointValue();
                    } else {
                        int diff = dataList.get(i).getPointValue() - dataList.get(i - 1).getPointValue();
                        return Math.max(diff, 0);
                    }
                })
                .toList();
    }

    // 工具方法：应用差值到对象
    private void applyDiffValues(List<MeasurePointData> dataList, List<Integer> diffList) {
        for (int i = 0; i < dataList.size(); i++) {
            if (i < diffList.size()) {
                dataList.get(i).setPointValue(diffList.get(i));
            }
        }
    }

    // 工具方法：合并测点数据到 overview
    private void mergeMeasureDataIntoOverview(Map<String, Map<String, Integer>> accountOverView,
                                              Map<String, Map<String, Integer>> measurePointDataMap) {
        // 将measurePointDataMap 的测点为posts和flowing的数据合并到accountOverView中

        for (Map.Entry<String, Map<String, Integer>> entry : measurePointDataMap.entrySet()) {
            String date = entry.getKey();
            Map<String, Integer> measureValues = entry.getValue();

            // 获取对应日期的概览数据，若不存在则新建一个
            Map<String, Integer> overviewValues = accountOverView.computeIfAbsent(date, k -> new LinkedHashMap<>());

            // 合并 posts 数据
            Integer postsValue = measureValues.get("posts");
            if (postsValue != null) {
                overviewValues.put("posts", postsValue);
            }

            // 合并 flowing 数据
            Integer flowingValue = measureValues.get("flowing");
            if (flowingValue != null) {
                overviewValues.put("flowing", flowingValue);
            }

            // 合并 active 数据
            Integer activeValue = measureValues.get("active");
            if (activeValue != null) {
                overviewValues.put("active", activeValue);
            }
        }
    }





}