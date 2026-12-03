package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.MeasurePointDataRepository;
import cn.callfans.social.api.config.api.entities.MeasurePointData;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MeasurePointDataRepositoryImpl extends BaseRepositoryImpl<MeasurePointData> implements MeasurePointDataRepository {
    @Override
    public BaseMapper<MeasurePointData> getMapper() {
        return buildMapper(MeasurePointData.class);
    }

    @Override
    public IService<MeasurePointData> getService() {
        return buildService(MeasurePointData.class);
    }

}
