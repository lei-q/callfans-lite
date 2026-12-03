package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.AccountProfileRepository;
import cn.callfans.social.api.config.api.entities.AccountProfile;
import cn.callfans.social.api.config.api.service.IAccountProfileService;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;


/**
 * @author lay
 */
@Service
@DS(DB.CS)

public class AccountProfileRepositoryImpl extends BaseRepositoryImpl<AccountProfile> implements AccountProfileRepository {

    @Resource
    private IAccountProfileService accountProfileService;


    @Override
    public BaseMapper<AccountProfile> getMapper() {
        return buildMapper(AccountProfile.class);
    }

    @Override
    public IService<AccountProfile> getService() {
        return buildService(AccountProfile.class);
    }

}
