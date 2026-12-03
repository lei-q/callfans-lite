package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.SystemScheduleTemplate;
import cn.callfans.social.api.config.server.mapper.SystemScheduleTemplateMapper;
import cn.callfans.social.api.config.api.service.ISystemScheduleTemplateService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 系统计划临时表 服务实现类
 * </p>
 *
 * @author zhuyakang_enginee
 * @since 2025-03-08
 */
@Service
@DS(DB.CS)

public class SystemScheduleTemplateServiceImpl extends ServiceImpl<SystemScheduleTemplateMapper, SystemScheduleTemplate> implements ISystemScheduleTemplateService {

}
