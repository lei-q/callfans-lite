package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.SystemPlanRelRepository;
import cn.callfans.social.api.config.api.entities.SystemPlanRel;
import cn.callfans.social.api.config.server.mapper.SystemPlanRelMapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月12日 14:16
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Service
@DS(DB.CS)
public class SystemPlanRelRepositoryImpl extends BaseRepositoryImpl<SystemPlanRel> implements SystemPlanRelRepository {

    @Resource
    private SystemPlanRelMapper systemPlanRelMapper;

    @Override
    public IService<SystemPlanRel> getService() {
        return buildService(SystemPlanRel.class);
    }

    @Override
    public BaseMapper<SystemPlanRel> getMapper() {
        return this.systemPlanRelMapper;
    }
}
