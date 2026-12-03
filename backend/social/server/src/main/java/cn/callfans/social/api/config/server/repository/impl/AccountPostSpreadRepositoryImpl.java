package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.AccountPostSpreadRepository;
import cn.callfans.social.api.config.api.entities.AccountPostSpread;
import cn.callfans.social.api.config.api.service.IAccountPostSpreadService;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper;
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

public class AccountPostSpreadRepositoryImpl extends BaseRepositoryImpl<AccountPostSpread> implements AccountPostSpreadRepository {

    @Resource
    private IAccountPostSpreadService spreadService;


    @Override
    public BaseMapper<AccountPostSpread> getMapper() {
        return buildMapper(AccountPostSpread.class);
    }

    @Override
    public IService<AccountPostSpread> getService() {
        return buildService(AccountPostSpread.class);
    }

    public LambdaUpdateChainWrapper<AccountPostSpread> getWrapper(){
        return spreadService.lambdaUpdate();
    }
}
