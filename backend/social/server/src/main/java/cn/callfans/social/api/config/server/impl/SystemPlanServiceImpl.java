package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.SystemPlan;
import cn.callfans.social.api.config.server.mapper.SystemPlanMapper;
import cn.callfans.social.api.config.api.service.ISystemPlanService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 计划表 服务实现类
 * </p>
 *
 * @author zhuyakang_enginee
 * @since 2024-11-08
 */
@Service
@DS(DB.CS)

public class SystemPlanServiceImpl extends ServiceImpl<SystemPlanMapper, SystemPlan> implements ISystemPlanService {


    @Resource
    private SystemPlanMapper systemPlanMapper;


}
