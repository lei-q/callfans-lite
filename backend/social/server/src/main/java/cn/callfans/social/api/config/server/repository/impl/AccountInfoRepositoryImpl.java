package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.AccountInfoRepository;
import cn.callfans.social.api.config.api.entities.AccountInfo;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;


@Service
@DS(DB.CS)

public class AccountInfoRepositoryImpl extends BaseRepositoryImpl<AccountInfo> implements AccountInfoRepository {
    @Override
    public BaseMapper<AccountInfo> getMapper() {
        return buildMapper(AccountInfo.class);
    }

    @Override
    public IService<AccountInfo> getService() {
        return buildService(AccountInfo.class);
    }
}

