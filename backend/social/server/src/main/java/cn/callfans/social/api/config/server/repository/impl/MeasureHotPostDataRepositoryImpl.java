package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.MeasureHotPostDataRepository;
import cn.callfans.social.api.config.api.entities.MeasureHotPostData;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MeasureHotPostDataRepositoryImpl extends BaseRepositoryImpl<MeasureHotPostData> implements MeasureHotPostDataRepository {
    @Override
    public BaseMapper<MeasureHotPostData> getMapper() {
        return buildMapper(MeasureHotPostData.class);
    }

    @Override
    public IService<MeasureHotPostData> getService() {
        return buildService(MeasureHotPostData.class);
    }
}
