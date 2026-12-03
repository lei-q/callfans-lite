package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.MobileNetworkRepository;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MobileNetworkRepositoryImpl extends BaseRepositoryImpl<MobileNetwork> implements MobileNetworkRepository {
    @Override
    public BaseMapper<MobileNetwork> getMapper() {
        return buildMapper(MobileNetwork.class);
    }

    @Override
    public IService<MobileNetwork> getService() {
        return buildService(MobileNetwork.class);
    }
}
