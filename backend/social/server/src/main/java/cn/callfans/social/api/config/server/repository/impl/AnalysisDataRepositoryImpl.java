package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.enums.DeviceStateEnum;
import cn.callfans.social.api.config.api.dto.datacenter.AnalysisDataPageDTO;
import cn.callfans.social.api.config.api.repository.AnalysisDataRepository;
import cn.callfans.social.api.config.api.vo.AccountGroupVO;
import cn.callfans.social.api.config.api.vo.Points.AnalysisDataVO;
import cn.callfans.social.api.config.api.entities.AnalysisDataExport;
import cn.callfans.social.api.config.api.entities.InternetPublicOpinionAnalysis;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import cn.callfans.social.api.config.server.mapper.InternetPublicOpinionAnalysisMapper;
import cn.callfans.social.api.config.server.mapper.MobileSuiteOrgMapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


@Service
@DS(DB.CS)

public class AnalysisDataRepositoryImpl extends BaseRepositoryImpl<InternetPublicOpinionAnalysis> implements AnalysisDataRepository {

    @Resource
    private InternetPublicOpinionAnalysisMapper internetPublicOpinionAnalysisMapper;
    @Resource
    private MobileSuiteOrgMapper mobileSuiteOrgMapper;

    @Override
    public IPage<AnalysisDataVO> page(AnalysisDataPageDTO pageDTO, List<String> lockIdsFromRedis) {

        IPage<AnalysisDataVO> analysisDataVOIPage = internetPublicOpinionAnalysisMapper.pageList(pageDTO, preprocessSortFields(pageDTO.getSortFields()), lockIdsFromRedis);
        analysisDataVOIPage.getRecords().forEach(analysisDataVO -> {
            analysisDataVO.setDeviceStatus(DeviceStateEnum.OFFLINE.name());
            if (mobileSuiteOrgMapper.exists(Wrappers.lambdaQuery(MobileSuiteOrg.class)
                    .eq(MobileSuiteOrg::getDeviceId, analysisDataVO.getDeviceId())
                    .eq(MobileSuiteOrg::getDeviceState, DeviceStateEnum.ONLINE))) {
                analysisDataVO.setDeviceStatus(DeviceStateEnum.ONLINE.name());
            }
        });
        return analysisDataVOIPage;
    }

    @Override
    public Page<AnalysisDataVO> findPage(Page<AnalysisDataVO> page, List<String> suiteIds, String appId, String groupName, String tag, String accountName, String deviceInfo, LocalDateTime startTime, LocalDateTime endTime,
                                         List<String> lockIds, Map<String, String> sortFields, List<String> deleteIds) {
        Page<AnalysisDataVO> analysisDataVOIPage = internetPublicOpinionAnalysisMapper.selectAnalysisPage(page, suiteIds, appId, groupName, tag, accountName,
                deviceInfo, startTime, endTime, lockIds, preprocessSortFields(sortFields), deleteIds);
        analysisDataVOIPage.getRecords().forEach(analysisDataVO -> {
            analysisDataVO.setDeviceStatus(DeviceStateEnum.OFFLINE.name());
            if (mobileSuiteOrgMapper.exists(Wrappers.lambdaQuery(MobileSuiteOrg.class)
                    .eq(MobileSuiteOrg::getDeviceId, analysisDataVO.getDeviceId())
                    .eq(MobileSuiteOrg::getDeviceState, DeviceStateEnum.ONLINE))) {
                analysisDataVO.setDeviceStatus(DeviceStateEnum.ONLINE.name());
            }
        });
        return analysisDataVOIPage;
    }

    /**
     * 预处理排序字段：将驼峰字段转换为下划线字段
     * @param sortFields 原始排序字段映射：{驼峰字段名: 排序方向(desc/asc)}
     * @return 转换后的排序字段映射：{下划线字段名: 排序方向}
     */
    public static Map<String, String> preprocessSortFields(Map<String, String> sortFields) {
        Map<String, String> processedSortFields = new HashMap<>();

        if (sortFields == null || sortFields.isEmpty()) {
            return processedSortFields;
        }

        // 遍历并转换字段名
        for (Map.Entry<String, String> entry : sortFields.entrySet()) {
            String camelField = entry.getKey();
            String direction = entry.getValue();

            // 将驼峰转换为下划线（使用 MyBatis-Plus 工具类）
            String underlineField = StringUtils.camelToUnderline(camelField);
            // 或使用自定义方法（若未依赖 MyBatis-Plus）
            // String underlineField = camelToUnderline(camelField);

            // 校验排序方向（可选，防止 SQL 注入）
            String validDirection = "desc".equalsIgnoreCase(direction) ? "desc" : "asc";

            processedSortFields.put(underlineField, validDirection);
        }

        return processedSortFields;
    }

    /**
     * 自定义驼峰转下划线方法（若未依赖 MyBatis-Plus）
     */
    private static String camelToUnderline(String camelStr) {
        if (camelStr == null || camelStr.isEmpty()) {
            return camelStr;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < camelStr.length(); i++) {
            char c = camelStr.charAt(i);
            if (Character.isUpperCase(c)) {
                sb.append("_").append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString().replaceFirst("^_", "");
    }

    @Override
    public List<AccountGroupVO> getAccountGroupsByAccId(String accId) {
        return internetPublicOpinionAnalysisMapper.getAccountGroupListByAccId(accId);
    }

    @Override
    public List<AnalysisDataExport> getAnalysisDataByAnalysisIds(List<String> analysisIds) {
        return internetPublicOpinionAnalysisMapper.selectAnalysisByAnalysisIds(analysisIds);
    }

    @Override
    public BaseMapper<InternetPublicOpinionAnalysis> getMapper() {
        return buildMapper(InternetPublicOpinionAnalysis.class);
    }

    @Override
    public IService<InternetPublicOpinionAnalysis> getService() {
        return buildService(InternetPublicOpinionAnalysis.class);
    }
}
