package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.UserAccount;
import cn.callfans.social.api.config.server.mapper.UserAccountMapper;
import cn.callfans.social.api.config.api.service.IUserAccountService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

@Service
@DS(DB.CS)

@Transactional(rollbackFor = Exception.class)
public class UserAccountServiceImpl extends ServiceImpl<UserAccountMapper, UserAccount> implements IUserAccountService {
}
