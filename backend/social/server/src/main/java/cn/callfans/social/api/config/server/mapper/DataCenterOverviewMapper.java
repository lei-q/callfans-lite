package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.vo.datacenter.GroupCountVO;
import cn.callfans.social.api.config.api.vo.datacenter.PostMetricAggVO;
import cn.callfans.social.api.config.api.vo.datacenter.PostMetricSumVO;
import cn.callfans.social.api.config.api.vo.datacenter.UserInfoSnapshotVO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public interface DataCenterOverviewMapper extends BaseMapper<DataOverviewTrafficAnalysis> {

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
     * 获取账号的其他数据
     *
     * @param page       分页参数
     * @param accountId  账号/昵称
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
     * 获取账号数据
     *
     * @param page       分页参数
     * @param suiteName  分组
     * @param accountId  账号/昵称
     * @param deviceNum  设备ip/序列号/别名
     * @param sourceType 应用id
     * @param startTime  开始时间
     * @param endTime    结束时间
     * @return 结果
     */
    /** @deprecated 已废弃，保留作参考：无调用方，已被 DataCenterAccountAggregator / DataCenterHotPostAggregator 取代。 */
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
                                            @Param("userAccountIds") List<String> userAccountIds
    );

    /**
     * 批量获取账号数据
     *
     * @param lockIds 锁id
     * @return 结果
     */
    /** @deprecated 已废弃，保留作参考：无调用方，已被 DataCenterAccountAggregator / DataCenterHotPostAggregator 取代。 */
    @Deprecated
    List<AccountData> selectAccountDataByIds(@Param("lockIds") List<String> lockIds,
                                             @Param("accountIds") List<String> accountIds,
                                             @Param("startTime") LocalDateTime startTime,
                                             @Param("endTime") LocalDateTime endTime,
                                             @Param("appId") String appId,
                                             @Param("userAccountIds") List<String> userAccountIds
    );

    /**
     * 批量获取账号数据
     *
     * @param lockIds 锁id
     * @return 结果
     */
    /** @deprecated 已废弃，保留作参考：无调用方，已被 DataCenterAccountAggregator / DataCenterHotPostAggregator 取代。 */
    @Deprecated
    List<DataCenterOverviewHotPostAll> selectHotPostDataByIds(@Param("accountIds") List<String> accountIds,
                                                              @Param("lockIds") List<String> lockIds,
                                                              @Param("startTime") LocalDateTime startTime,
                                                              @Param("endTime") LocalDateTime endTime);

    /**
     * 读取采集脚本落库的作品指标最新态（social_post_metrics）原始行。
     * <p>
     * 时间范围为半开区间 [rangeStart, rangeEndExclusive)，由 {@link #rangeStart(LocalDateTime)} /
     * {@link #rangeEndExclusive(LocalDateTime)} 规整（按天，含结束当天）。
     * </p>
     */
    List<DataOverviewTrafficAnalysis> selectPostMetrics(@Param("accountIds") List<String> accountIds,
                                                        @Param("sourceType") String sourceType,
                                                        @Param("accountIdLike") String accountIdLike,
                                                        @Param("ids") List<String> ids,
                                                        @Param("rangeStart") LocalDateTime rangeStart,
                                                        @Param("rangeEndExclusive") LocalDateTime rangeEndExclusive,
                                                        @Param("limit") Integer limit);

    /** 时间范围内在 social_post_metrics 有数据的账号 ID（账号列表行集来源之一）。 */
    List<String> selectPostMetricAccountIds(@Param("sourceType") String sourceType,
                                            @Param("rangeStart") LocalDateTime rangeStart,
                                            @Param("rangeEndExclusive") LocalDateTime rangeEndExclusive);

    /** 时间范围内在 social_s_xhs_user_info_ocr 有快照的账号 ID（账号列表行集来源之二）。 */
    List<String> selectUserInfoAccountIds(@Param("rangeStart") LocalDateTime rangeStart,
                                          @Param("rangeEndExclusive") LocalDateTime rangeEndExclusive);

    /** 按账号一次聚合作品指标。 */
    List<PostMetricAggVO> aggregatePostMetricsByAccount(@Param("accountIds") List<String> accountIds,
                                                        @Param("sourceType") String sourceType,
                                                        @Param("rangeStart") LocalDateTime rangeStart,
                                                        @Param("rangeEndExclusive") LocalDateTime rangeEndExclusive);

    /** 作品指标整体求和（热帖/其他数据“总计”）。accountIds 为空表示不按账号过滤。 */
    PostMetricSumVO sumPostMetrics(@Param("accountIds") List<String> accountIds,
                                   @Param("sourceType") String sourceType,
                                   @Param("rangeStart") LocalDateTime rangeStart,
                                   @Param("rangeEndExclusive") LocalDateTime rangeEndExclusive);

    /**
     * 账号快照（SQLite）：每个账号取 collection_time 小于 beforeExclusive 且小于 untilExclusive 的最新一行。
     */
    List<UserInfoSnapshotVO> selectUserInfoSnapshots(@Param("accountIds") List<String> accountIds,
                                                     @Param("beforeExclusive") LocalDateTime beforeExclusive,
                                                     @Param("untilExclusive") LocalDateTime untilExclusive);

    /** 每个账号的社群数（不同 group_name 个数）。 */
    List<GroupCountVO> selectGroupCounts(@Param("accountIds") List<String> accountIds,
                                         @Param("rangeStart") LocalDateTime rangeStart,
                                         @Param("rangeEndExclusive") LocalDateTime rangeEndExclusive);

    /** 起始日 00:00:00；null 表示不限。 */
    static LocalDateTime rangeStart(LocalDateTime startTime) {
        return startTime == null ? null : startTime.toLocalDate().atStartOfDay();
    }

    /** 结束日次日 00:00:00（半开区间上界，结束当天包含在内）；null 表示不限。 */
    static LocalDateTime rangeEndExclusive(LocalDateTime endTime) {
        return endTime == null ? null : endTime.toLocalDate().plusDays(1).atStartOfDay();
    }
}
