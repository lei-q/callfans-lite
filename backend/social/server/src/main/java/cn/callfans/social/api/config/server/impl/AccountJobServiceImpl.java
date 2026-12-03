package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.AccountJob;
import cn.callfans.social.api.config.server.mapper.AccountJobMapper;
import cn.callfans.social.api.config.api.service.IAccountJobService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class AccountJobServiceImpl extends ServiceImpl<AccountJobMapper, AccountJob> implements IAccountJobService {
}
