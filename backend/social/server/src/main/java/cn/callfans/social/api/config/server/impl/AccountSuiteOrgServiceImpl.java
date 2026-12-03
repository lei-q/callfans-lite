package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.AccountSuiteOrg;
import cn.callfans.social.api.config.server.mapper.AccountSuiteOrgMapper;
import cn.callfans.social.api.config.api.service.IAccountSuiteOrgService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 账号分组关联表 服务实现类
 * </p>
 *
 * @author Harman/Kardon
 * @since 2025-02-26
 */
@Service
@DS(DB.CS)

public class AccountSuiteOrgServiceImpl extends ServiceImpl<AccountSuiteOrgMapper, AccountSuiteOrg> implements IAccountSuiteOrgService {

}
