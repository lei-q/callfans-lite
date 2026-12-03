package cn.callfans.social.api.config.server.repository.impl;



import cn.callfans.social.api.config.api.repository.DataOverviewTrafficAnalysisRepository;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.vo.datacenter.GroupCountVO;
import cn.callfans.social.api.config.api.vo.datacenter.PostMetricAggVO;
import cn.callfans.social.api.config.api.vo.datacenter.PostMetricSumVO;
import cn.callfans.social.api.config.api.vo.datacenter.UserInfoSnapshotVO;
import cn.callfans.social.api.config.server.mapper.DataCenterOverviewMapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
@DS(DB.CS)

public class DataOverviewTrafficAnalysisRepositoryImpl extends BaseRepositoryImpl<DataOverviewTrafficAnalysis> implements DataOverviewTrafficAnalysisRepository {
    @Override
    public BaseMapper<DataOverviewTrafficAnalysis> getMapper() {
        return buildMapper(DataOverviewTrafficAnalysis.class);
    }

    @Override
    public IService<DataOverviewTrafficAnalysis> getService() {
        return buildService(DataOverviewTrafficAnalysis.class);
    }

    @Resource
    private DataCenterOverviewMapper dataCenterOverviewMapper;

    /**
     * 获取账号下所有热帖数据
     */
    @Override
    public Page<DataCenterOverviewHotPostAll> selectAccountHotPostDataPage(Page<DataOverviewTrafficAnalysis> page, String suiteName, String accountId, String deviceNum, List<String> deviceIds, String sourceType, LocalDateTime startTime, LocalDateTime endTime, Map<String, String> sortFields, List<String> lockIds, List<String> deleteIds, List<String> userAccountIds) {
        return dataCenterOverviewMapper.selectAccountHotPostDataPage(page, suiteName, accountId, deviceNum, deviceIds, sourceType, startTime, endTime, sortFields, lockIds, deleteIds, userAccountIds);
    }

    /**
     * 获取非账号下所有其他数据
     */
    @Override
    public Page<DataCenterOverviewHotPostAll> selectOtherPostDataPage(Page<DataOverviewTrafficAnalysis> page, String accountId, List<String> deviceIds, String sourceType, LocalDateTime startTime, LocalDateTime endTime, Map<String, String> sortFields, List<String> lockIds, List<String> deleteIds, List<String> userAccountIds) {
        return dataCenterOverviewMapper.selectOtherPostDataPage(page, accountId, deviceIds, sourceType, startTime, endTime, sortFields, lockIds, deleteIds, userAccountIds);
    }

    /**
     * 获取账号下所有数据
     */
    @Override
    public Page<AccountData> selectAccountDataPage(Page<DataOverviewTrafficAnalysis> page, String suiteName, String accountId, String deviceNum, List<String> deviceIds, String sourceType, LocalDateTime startTime, LocalDateTime endTime, Map<String, String> sortFields, List<String> lockIds, List<String> deleteIds, List<String> userAccountIds) {
        return dataCenterOverviewMapper.selectAccountDataPage(page, suiteName, accountId, deviceNum, deviceIds, sourceType, startTime, endTime, sortFields, lockIds, deleteIds, userAccountIds);
    }

    /**
     * 账号数据
     */
    @Override
    public List<AccountData> selectAccountDataByIds(List<String> lockIds, List<String> accountIds, LocalDateTime startTime, LocalDateTime endTime, String appId, List<String> userAccountIds) {
        return dataCenterOverviewMapper.selectAccountDataByIds(lockIds, accountIds, startTime, endTime, appId, userAccountIds);
    }

    /**
     * 热帖数据
     */
    @Override
    public List<DataCenterOverviewHotPostAll> selectHotPostDataByIds(List<String> accountIds, List<String> lockIds, LocalDateTime startTime, LocalDateTime endTime) {
        return dataCenterOverviewMapper.selectHotPostDataByIds(accountIds, lockIds, startTime, endTime);
    }

    @Override
    public List<DataOverviewTrafficAnalysis> selectPostMetrics(List<String> accountIds, String sourceType,
                                                              String accountIdLike, List<String> ids,
                                                              LocalDateTime startTime, LocalDateTime endTime,
                                                              Integer limit) {
        return dataCenterOverviewMapper.selectPostMetrics(accountIds, sourceType, accountIdLike, ids,
                DataCenterOverviewMapper.rangeStart(startTime), DataCenterOverviewMapper.rangeEndExclusive(endTime), limit);
    }

    @Override
    public List<String> selectPostMetricAccountIds(String sourceType, LocalDateTime startTime, LocalDateTime endTime) {
        return dataCenterOverviewMapper.selectPostMetricAccountIds(sourceType,
                DataCenterOverviewMapper.rangeStart(startTime), DataCenterOverviewMapper.rangeEndExclusive(endTime));
    }

    @Override
    public List<String> selectUserInfoAccountIds(LocalDateTime startTime, LocalDateTime endTime) {
        return dataCenterOverviewMapper.selectUserInfoAccountIds(
                DataCenterOverviewMapper.rangeStart(startTime), DataCenterOverviewMapper.rangeEndExclusive(endTime));
    }

    @Override
    public List<PostMetricAggVO> aggregatePostMetricsByAccount(List<String> accountIds, String sourceType,
                                                               LocalDateTime startTime, LocalDateTime endTime) {
        return dataCenterOverviewMapper.aggregatePostMetricsByAccount(accountIds, sourceType,
                DataCenterOverviewMapper.rangeStart(startTime), DataCenterOverviewMapper.rangeEndExclusive(endTime));
    }

    @Override
    public PostMetricSumVO sumPostMetrics(List<String> accountIds, String sourceType,
                                          LocalDateTime startTime, LocalDateTime endTime) {
        return dataCenterOverviewMapper.sumPostMetrics(accountIds, sourceType,
                DataCenterOverviewMapper.rangeStart(startTime), DataCenterOverviewMapper.rangeEndExclusive(endTime));
    }

    @Override
    public List<UserInfoSnapshotVO> selectUserInfoSnapshots(List<String> accountIds, LocalDateTime beforeDay, LocalDateTime untilDay) {
        return dataCenterOverviewMapper.selectUserInfoSnapshots(accountIds,
                DataCenterOverviewMapper.rangeStart(beforeDay), DataCenterOverviewMapper.rangeEndExclusive(untilDay));
    }

    @Override
    public List<GroupCountVO> selectGroupCounts(List<String> accountIds, LocalDateTime startTime, LocalDateTime endTime) {
        return dataCenterOverviewMapper.selectGroupCounts(accountIds,
                DataCenterOverviewMapper.rangeStart(startTime), DataCenterOverviewMapper.rangeEndExclusive(endTime));
    }
}
