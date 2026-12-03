package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.CoolApkHotDataRepository;
import cn.callfans.social.api.config.api.entities.CoolApkHotData;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class CoolApkHotDataRepositoryImpl extends BaseRepositoryImpl<CoolApkHotData> implements CoolApkHotDataRepository {
    @Override
    public BaseMapper<CoolApkHotData> getMapper() {
        return buildMapper(CoolApkHotData.class);
    }

    @Override
    public IService<CoolApkHotData> getService() {
        return buildService(CoolApkHotData.class);
    }
}
