package cn.callfans.social.api.config.server.repository.impl.workstation;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.workstation.Project;
import cn.callfans.social.api.config.api.repository.workstation.ProjectRepository;
import cn.callfans.social.api.config.server.repository.impl.BaseRepositoryImpl;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

/**
 * 项目 Repository 实现(走 BaseRepositoryImpl 的 SpringUtil.getBean 机制)。
 *
 * @author lja
 * @since 2026-08-27
 */
@Service
@DS(DB.CS)
public class ProjectRepositoryImpl extends BaseRepositoryImpl<Project> implements ProjectRepository {

    @Override
    public BaseMapper<Project> getMapper() {
        return buildMapper(Project.class);
    }

    @Override
    public IService<Project> getService() {
        return buildService(Project.class);
    }
}