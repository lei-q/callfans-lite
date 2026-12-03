package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.AccountPostSpreadDetRepository;
import cn.callfans.social.api.config.api.entities.AccountPostSpreadDet;
import cn.callfans.social.api.config.api.service.IAccountPostSpreadDetService;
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

public class AccountPostSpreadDetRepositoryImpl extends BaseRepositoryImpl<AccountPostSpreadDet> implements AccountPostSpreadDetRepository {

    @Resource
    private IAccountPostSpreadDetService spreadDetService;


    @Override
    public BaseMapper<AccountPostSpreadDet> getMapper() {
        return buildMapper(AccountPostSpreadDet.class);
    }

    @Override
    public IService<AccountPostSpreadDet> getService() {
        return buildService(AccountPostSpreadDet.class);
    }

    public LambdaUpdateChainWrapper<AccountPostSpreadDet> getWrapper(){
        return spreadDetService.lambdaUpdate();
    }
}
