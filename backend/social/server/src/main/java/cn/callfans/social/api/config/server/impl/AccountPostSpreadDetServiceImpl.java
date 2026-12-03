package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.AccountPostSpreadDet;
import cn.callfans.social.api.config.server.mapper.AccountPostSpreadDetMapper;
import cn.callfans.social.api.config.api.service.IAccountPostSpreadDetService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 账号帖子推广明细表 服务实现类
 * </p>
 *
 * @author lay
 * @since 2024-05-16
 */
@Service
@DS(DB.CS)

public class AccountPostSpreadDetServiceImpl extends ServiceImpl<AccountPostSpreadDetMapper, AccountPostSpreadDet> implements IAccountPostSpreadDetService {

}
