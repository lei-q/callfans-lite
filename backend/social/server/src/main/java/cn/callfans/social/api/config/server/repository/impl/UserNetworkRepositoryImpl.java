package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.social.api.config.api.entities.UserNetwork;
import cn.callfans.social.api.config.api.repository.UserNetworkRepository;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)
public class UserNetworkRepositoryImpl extends BaseRepositoryImpl<UserNetwork> implements UserNetworkRepository {
    @Override
    public BaseMapper<UserNetwork> getMapper() {
        return buildMapper(UserNetwork.class);
    }

    @Override
    public IService<UserNetwork> getService() {
        return buildService(UserNetwork.class);
    }
}
