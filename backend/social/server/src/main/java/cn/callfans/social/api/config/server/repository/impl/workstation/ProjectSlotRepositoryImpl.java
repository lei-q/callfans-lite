package cn.callfans.social.api.config.server.repository.impl.workstation;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.workstation.ProjectSlot;
import cn.callfans.social.api.config.api.repository.workstation.ProjectSlotRepository;
import cn.callfans.social.api.config.server.repository.impl.BaseRepositoryImpl;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

/**
 * 项目-槽位 Repository 实现。
 *
 * @author lja
 * @since 2026-08-27
 */
@Service
@DS(DB.CS)
public class ProjectSlotRepositoryImpl extends BaseRepositoryImpl<ProjectSlot> implements ProjectSlotRepository {

    @Override
    public BaseMapper<ProjectSlot> getMapper() {
        return buildMapper(ProjectSlot.class);
    }

    @Override
    public IService<ProjectSlot> getService() {
        return buildService(ProjectSlot.class);
    }
}