package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.MeasurePointRepository;
import cn.callfans.social.api.config.api.entities.MeasurePoint;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MeasurePointRepositoryImpl extends BaseRepositoryImpl<MeasurePoint> implements MeasurePointRepository {
    @Override
    public BaseMapper<MeasurePoint> getMapper() {
        return buildMapper(MeasurePoint.class);
    }

    @Override
    public IService<MeasurePoint> getService() {
        return buildService(MeasurePoint.class);
    }
}
