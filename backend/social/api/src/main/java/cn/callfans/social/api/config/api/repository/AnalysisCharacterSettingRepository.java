package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.dto.analysis.AnalysisUpdateDTO;
import cn.callfans.social.api.config.api.entities.AnalysisCharacterSetting;


public interface AnalysisCharacterSettingRepository extends BaseRepository<AnalysisCharacterSetting>{

    void updateSetting(AnalysisUpdateDTO setting);
}
