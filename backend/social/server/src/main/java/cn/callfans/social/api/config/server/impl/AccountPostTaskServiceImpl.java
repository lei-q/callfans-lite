package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.AccountPostTask;
import cn.callfans.social.api.config.server.mapper.AccountPostTaskMapper;
import cn.callfans.social.api.config.api.service.IAccountPostTaskService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 账号发帖任务表 服务实现类
 * </p>
 *
 * @author lay
 * @since 2024-05-12
 */
@Service
@DS(DB.CS)

public class AccountPostTaskServiceImpl extends ServiceImpl<AccountPostTaskMapper, AccountPostTask> implements IAccountPostTaskService {

}
