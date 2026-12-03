package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.AccountPostTaskDetRepository;
import cn.callfans.social.api.config.api.entities.AccountPostTaskDet;
import cn.callfans.social.api.config.api.service.IAccountPostTaskDetService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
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

public class AccountPostTaskDetRepositoryImpl extends BaseRepositoryImpl<AccountPostTaskDet> implements AccountPostTaskDetRepository {

    @Resource
    private IAccountPostTaskDetService accountPostTaskDetService;


    @Override
    public BaseMapper<AccountPostTaskDet> getMapper() {
        return buildMapper(AccountPostTaskDet.class);
    }

    @Override
    public IService<AccountPostTaskDet> getService() {
        return buildService(AccountPostTaskDet.class);
    }

    public LambdaUpdateChainWrapper<AccountPostTaskDet> getWrapper() {
        return accountPostTaskDetService.lambdaUpdate();
    }

    @Override
    public int delByMasterId(Long msterId) {
        LambdaQueryWrapper<AccountPostTaskDet> wrapper = Wrappers.lambdaQuery();
        accountPostTaskDetService.remove(wrapper.eq(AccountPostTaskDet::getPostTaskId, msterId));
        return 0;
    }
}
