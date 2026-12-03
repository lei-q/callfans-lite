package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.entities.AccountPostTask;

/**
 * @author lay
 */
public interface AccountPostTaskRepository extends BaseRepository<AccountPostTask>  {
    AccountPostTask getOneByJobName(String jobName);
}
