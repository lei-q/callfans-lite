package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.MeasurePointBaseDataRepository;
import cn.callfans.social.api.config.api.entities.MeasurePointBaseData;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MeasurePointBaseDataRepositoryImpl extends BaseRepositoryImpl<MeasurePointBaseData> implements MeasurePointBaseDataRepository {
    @Override
    public BaseMapper<MeasurePointBaseData> getMapper() {
        return buildMapper(MeasurePointBaseData.class);
    }

    @Override
    public IService<MeasurePointBaseData> getService() {
        return buildService(MeasurePointBaseData.class);
    }
}
