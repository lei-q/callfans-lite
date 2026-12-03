package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.UserAccountRepository;
import cn.callfans.social.api.config.api.entities.UserAccount;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class UserAccountRepositoryImpl extends BaseRepositoryImpl<UserAccount> implements UserAccountRepository {
    @Override
    public BaseMapper<UserAccount> getMapper() {
        return buildMapper(UserAccount.class);
    }

    @Override
    public IService<UserAccount> getService() {
        return buildService(UserAccount.class);
    }
}
