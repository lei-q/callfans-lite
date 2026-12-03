package cn.callfans.social.api.config.server.impl;

import cn.callfans.social.api.config.api.entities.UserNetwork;
import cn.callfans.social.api.config.api.service.IUserNetworkService;
import cn.callfans.social.api.config.server.mapper.UserNetworkMapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)
public class UserNetworkServiceImpl extends ServiceImpl<UserNetworkMapper, UserNetwork> implements IUserNetworkService {
}
