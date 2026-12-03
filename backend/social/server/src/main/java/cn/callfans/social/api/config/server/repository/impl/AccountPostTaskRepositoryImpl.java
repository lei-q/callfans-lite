package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.AccountPostTaskRepository;
import cn.callfans.social.api.config.api.entities.AccountPostTask;
import cn.callfans.social.api.config.api.service.IAccountPostTaskService;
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

public class AccountPostTaskRepositoryImpl extends BaseRepositoryImpl<AccountPostTask> implements AccountPostTaskRepository {

    @Resource
    private IAccountPostTaskService postTaskService;


    @Override
    public BaseMapper<AccountPostTask> getMapper() {
        return buildMapper(AccountPostTask.class);
    }

    @Override
    public IService<AccountPostTask> getService() {
        return postTaskService;
    }

    public LambdaUpdateChainWrapper<AccountPostTask> getWrapper(){
        return postTaskService.lambdaUpdate();
    }

    @Override
    public AccountPostTask getOneByJobName(String jobName) {
        return postTaskService.lambdaQuery().eq(AccountPostTask::getJobName, jobName).last("limit 1").one();
    }
}
