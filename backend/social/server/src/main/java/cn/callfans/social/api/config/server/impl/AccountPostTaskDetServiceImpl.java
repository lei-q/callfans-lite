package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.AccountPostTaskDet;
import cn.callfans.social.api.config.server.mapper.AccountPostTaskDetMapper;
import cn.callfans.social.api.config.api.service.IAccountPostTaskDetService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 账号发帖任务子表 服务实现类
 * </p>
 *
 * @author lay
 * @since 2024-05-12
 */
@Service
@DS(DB.CS)

public class AccountPostTaskDetServiceImpl extends ServiceImpl<AccountPostTaskDetMapper, AccountPostTaskDet> implements IAccountPostTaskDetService {

}
