package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.AccountProfile;
import cn.callfans.social.api.config.server.mapper.AccountProfileMapper;
import cn.callfans.social.api.config.api.service.IAccountProfileService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 账号关联关系表 服务实现类
 * </p>
 *
 * @author zhuyk
 * @since 2024-05-06
 */
@Service
@DS(DB.CS)

public class AccountProfileServiceImpl extends ServiceImpl<AccountProfileMapper, AccountProfile> implements IAccountProfileService {

}
