package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.SystemTaskSchedule;
import cn.callfans.social.api.config.server.mapper.SystemTaskScheduleMapper;
import cn.callfans.social.api.config.api.service.ISystemTaskScheduleService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 计划日程表 服务实现类
 * </p>
 *
 * @author zhuyakang_enginee
 * @since 2024-12-02
 */
@Service
@DS(DB.CS)

public class SystemTaskScheduleServiceImpl extends ServiceImpl<SystemTaskScheduleMapper, SystemTaskSchedule> implements ISystemTaskScheduleService {

}
