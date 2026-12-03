package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.AccountInterestedOrg;
import cn.callfans.social.api.config.server.mapper.AccountInterestedOrgMapper;
import cn.callfans.social.api.config.api.service.IAccountInterestedOrgService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 账号兴趣关联表 服务实现类
 * </p>
 *
 * @author zhuyk
 * @since 2024-05-06
 */
@Service
@DS(DB.CS)

public class AccountInterestedOrgServiceImpl extends ServiceImpl<AccountInterestedOrgMapper, AccountInterestedOrg> implements IAccountInterestedOrgService {

}
