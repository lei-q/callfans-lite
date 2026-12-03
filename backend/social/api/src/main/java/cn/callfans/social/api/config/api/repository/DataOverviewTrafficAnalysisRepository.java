package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.vo.datacenter.GroupCountVO;
import cn.callfans.social.api.config.api.vo.datacenter.PostMetricAggVO;
import cn.callfans.social.api.config.api.vo.datacenter.PostMetricSumVO;
import cn.callfans.social.api.config.api.vo.datacenter.UserInfoSnapshotVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public interface DataOverviewTrafficAnalysisRepository extends BaseRepository<DataOverviewTrafficAnalysis> {
    /**
     * @deprecated 已重构为 DataCenterHotPostAggregator.aggregateHotPost + Java 聚合。
     *             原 SQL 多 JOIN + ROW_NUMBER 性能差,Java 聚合更快。请勿再调用本方法。
     */
    @Deprecated
    Page<DataCenterOverviewHotPostAll> selectAccountHotPostDataPage(Page<DataOverviewTrafficAnalysis> page,
                                                                    @Param("suiteName") String suiteName,
                                                                    @Param("accountId") String accountId,
                                                                    @Param("deviceNum") String deviceNum,
                                                                    @Param("deviceIds") List<String> deviceIds,
                                                                    @Param("sourceType") String sourceType,
                                                                    @Param("startTime") LocalDateTime startTime,
                                                                    @Param("endTime") LocalDateTime endTime,
                                                                    @Param("sortFields") Map<String, String> sortFields,
                                                                    @Param("lockIds") List<String> lockIds,
                                                                    @Param("deleteIds") List<String> deleteIds,
                                                                    @Param("userAccountIds") List<String> userAccountIds);

    /**
     * 其他数据
     *
     * @param page       分页参数
     * @param accountId  账号id
     * @param sourceType 应用id
     * @return 结果
     * @deprecated 已重构为 DataCenterHotPostAggregator.aggregateOtherPost + Java 聚合。
     *             原 SQL 多 JOIN + ROW_NUMBER 性能差,Java 聚合更快。请勿再调用本方法。
     */
    @Deprecated
    Page<DataCenterOverviewHotPostAll> selectOtherPostDataPage(Page<DataOverviewTrafficAnalysis> page,
                                                               @Param("accountId") String accountId,
                                                               @Param("deviceIds") List<String> deviceIds,
                                                               @Param("sourceType") String sourceType,
                                                               @Param("startTime") LocalDateTime startTime,
                                                               @Param("endTime") LocalDateTime endTime,
                                                               @Param("sortFields") Map<String, String> sortFields,
                                                               @Param("lockIds") List<String> lockIds,
                                                               @Param("deleteIds") List<String> deleteIds,
                                                               @Param("userAccountIds") List<String> userAccountIds);


    /**
     * 账号数据
     *
     * @param page       分页参数
     * @param suiteName  分组
     * @param accountId  账号id
     * @param sourceType 应用id
     * @param startTime  开始时间
     * @param endTime    结束时间
     * @return 账号数据
     */
    /** @deprecated 已废弃，保留作参考：无调用方。 */
    @Deprecated
    Page<AccountData> selectAccountDataPage(Page<DataOverviewTrafficAnalysis> page,
                                            @Param("suiteName") String suiteName,
                                            @Param("accountId") String accountId,
                                            @Param("deviceNum") String deviceNum,
                                            @Param("deviceIds") List<String> deviceIds,
                                            @Param("sourceType") String sourceType,
                                            @Param("startTime") LocalDateTime startTime,
                                            @Param("endTime") LocalDateTime endTime,
                                            @Param("sortFields") Map<String, String> sortFields,
                                            @Param("lockIds") List<String> lockIds,
                                            @Param("deleteIds") List<String> deleteIds,
                                            @Param("userAccountIds") List<String> userAccountIds);

    /**
     * 账号数据
     *
     * @param lockIds id集合
     * @return 账号数据
     */
    /** @deprecated 已废弃，保留作参考：无调用方。 */
    @Deprecated
    List<AccountData> selectAccountDataByIds(@Param("lockIds") List<String> lockIds,
                                             @Param("accountIds") List<String> accountIds,
                                             @Param("startTime") LocalDateTime startTime,
                                             @Param("endTime") LocalDateTime endTime,
                                             @Param("appId") String appId,
                                             @Param("userAccountIds") List<String> userAccountIds);

    /**
     * 热帖数据
     *
     * @param lockIds 锁id
     * @return 热帖数据
     */
    /** @deprecated 已废弃，保留作参考：无调用方。 */
    @Deprecated
    List<DataCenterOverviewHotPostAll> selectHotPostDataByIds(@Param("accountIds") List<String> accountIds,
                                                              @Param("lockIds") List<String> lockIds,
                                                              @Param("startTime") LocalDateTime startTime,
                                                              @Param("endTime") LocalDateTime endTime);

    /**
     * 读取采集脚本落库的作品指标最新态（social_post_metrics）原始行。
     * 时间范围按天、含结束当天（实现里规整为半开区间，查询不再对列套 DATE()）。
     */
    List<DataOverviewTrafficAnalysis> selectPostMetrics(@Param("accountIds") List<String> accountIds,
                                                        @Param("sourceType") String sourceType,
                                                        @Param("accountIdLike") String accountIdLike,
                                                        @Param("ids") List<String> ids,
                                                        @Param("startTime") LocalDateTime startTime,
                                                        @Param("endTime") LocalDateTime endTime,
                                                        @Param("limit") Integer limit);

    /** 时间范围内在 social_post_metrics 有数据的账号 ID（账号列表行集来源之一）。 */
    List<String> selectPostMetricAccountIds(@Param("sourceType") String sourceType,
                                            @Param("startTime") LocalDateTime startTime,
                                            @Param("endTime") LocalDateTime endTime);

    /** 时间范围内在账号快照表（user_info_ocr）有数据的账号 ID（账号列表行集来源之二）。 */
    List<String> selectUserInfoAccountIds(LocalDateTime startTime, LocalDateTime endTime);

    /** 按账号一次聚合作品指标（SQL 端 SUM/COUNT/AVG）。 */
    List<PostMetricAggVO> aggregatePostMetricsByAccount(List<String> accountIds, String sourceType,
                                                        LocalDateTime startTime, LocalDateTime endTime);

    /** 作品指标整体求和（热帖/其他数据总计）。 */
    PostMetricSumVO sumPostMetrics(List<String> accountIds, String sourceType,
                                   LocalDateTime startTime, LocalDateTime endTime);

    /**
     * 账号快照（SQLite）：每个账号取 collection_time 早于 beforeDay 起始（不含）且早于 untilDay 次日起始（不含）的最新一行。
     *
     * @param beforeDay 下界日：取该日 00:00:00 之前的最新一行；null 不限
     * @param untilDay  上界日：取该日（含当天）之前的最新一行；null 不限
     */
    List<UserInfoSnapshotVO> selectUserInfoSnapshots(List<String> accountIds, LocalDateTime beforeDay, LocalDateTime untilDay);

    /** 每个账号的社群数（不同 group_name 个数）；时间均为空表示全部历史。 */
    List<GroupCountVO> selectGroupCounts(List<String> accountIds, LocalDateTime startTime, LocalDateTime endTime);
}
