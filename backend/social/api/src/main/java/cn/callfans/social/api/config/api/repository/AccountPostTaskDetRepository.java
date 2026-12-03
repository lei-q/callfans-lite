package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.entities.AccountPostTaskDet;

/**
 * @author lay
 */
public interface AccountPostTaskDetRepository extends BaseRepository<AccountPostTaskDet>  {
    int delByMasterId(Long msterId);
}
