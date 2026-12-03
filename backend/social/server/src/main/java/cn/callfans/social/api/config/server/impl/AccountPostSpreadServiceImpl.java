package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.AccountPostSpread;
import cn.callfans.social.api.config.api.service.IAccountPostSpreadService;
import cn.callfans.social.api.config.server.mapper.AccountPostSpreadMapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 账号帖子推广 服务实现类
 * </p>
 *
 * @author lay
 * @since 2024-05-12
 */
@Service
@DS(DB.CS)

public class AccountPostSpreadServiceImpl extends ServiceImpl<AccountPostSpreadMapper, AccountPostSpread> implements IAccountPostSpreadService {

}
