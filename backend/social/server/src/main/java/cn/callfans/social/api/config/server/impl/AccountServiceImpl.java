package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.server.mapper.AccountMapper;
import cn.callfans.social.api.config.api.service.IAccountService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

/**
 * <p>
 * 应用账号表 服务实现类
 * </p>
 *
 * @author zhuyk
 * @since 2024-05-06
 */
@Service
@DS(DB.CS)

@Transactional(rollbackFor = Exception.class)
public class AccountServiceImpl extends ServiceImpl<AccountMapper, Account> implements IAccountService {

}
