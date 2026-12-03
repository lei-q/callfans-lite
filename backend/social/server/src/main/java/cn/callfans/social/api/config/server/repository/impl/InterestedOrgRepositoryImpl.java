package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.InterestedOrgRepository;
import cn.callfans.social.api.config.api.entities.AccountInterestedOrg;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月11日 14:27
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Service
@DS(DB.CS)

public class InterestedOrgRepositoryImpl extends BaseRepositoryImpl<AccountInterestedOrg> implements InterestedOrgRepository {

    @Override
    public BaseMapper<AccountInterestedOrg> getMapper() {
        return buildMapper(AccountInterestedOrg.class);
    }

    @Override
    public IService<AccountInterestedOrg> getService() {
        return buildService(AccountInterestedOrg.class);
    }
}
