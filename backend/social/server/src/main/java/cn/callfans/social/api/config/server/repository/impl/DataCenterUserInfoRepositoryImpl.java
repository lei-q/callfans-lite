package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.DataCenterUserInfoRepository;
import cn.callfans.social.api.config.api.entities.DataCenterUserInfo;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class DataCenterUserInfoRepositoryImpl extends BaseRepositoryImpl<DataCenterUserInfo> implements DataCenterUserInfoRepository {
    @Override
    public BaseMapper<DataCenterUserInfo> getMapper() {
        return buildMapper(DataCenterUserInfo.class);
    }

    @Override
    public IService<DataCenterUserInfo> getService() {
        return buildService(DataCenterUserInfo.class);
    }

}
