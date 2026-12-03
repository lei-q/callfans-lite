package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.dto.analysis.AnalysisUpdateDTO;
import cn.callfans.social.api.config.api.entities.InternetPublicOpinionAnalysis;
import cn.callfans.social.api.config.api.repository.AnalysisCharacterSettingRepository;
import cn.callfans.social.api.config.api.entities.AnalysisCharacterSetting;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import com.baomidou.mybatisplus.extension.toolkit.ChainWrappers;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;


@Service
@DS(DB.CS)

public class AnalysisCharacterSettingRepositoryImpl extends BaseRepositoryImpl<AnalysisCharacterSetting> implements AnalysisCharacterSettingRepository {

    @Override
    public void updateSetting(AnalysisUpdateDTO setting) {
        ChainWrappers.lambdaUpdateChain(InternetPublicOpinionAnalysis.class)
                .eq(InternetPublicOpinionAnalysis::getId, setting.getAnalysisId())
                .set(StrUtil.isNotBlank(setting.getSettingId()), InternetPublicOpinionAnalysis::getAgentId, setting.getSettingId())
                .set(StrUtil.isNotBlank(setting.getGroupTag()), InternetPublicOpinionAnalysis::getGroupTags, setting.getGroupTag())
                .update();
    }

    @Override
    public BaseMapper<AnalysisCharacterSetting> getMapper() {
        return buildMapper(AnalysisCharacterSetting.class);
    }

    @Override
    public IService<AnalysisCharacterSetting> getService() {
        return buildService(AnalysisCharacterSetting.class);
    }
}
