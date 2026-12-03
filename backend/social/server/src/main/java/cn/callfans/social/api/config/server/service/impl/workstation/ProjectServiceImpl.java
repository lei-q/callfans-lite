package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.workstation.Project;
import cn.callfans.social.api.config.server.mapper.workstation.ProjectMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

/**
 * Project 的 ServiceImpl(被 BaseRepositoryImpl.buildService 按名查找)。
 * <p>
 * Bean 名必须为 {@code projectEntityServiceImpl}(对应 entity 的 lowerFirst + "ServiceImpl"),
 * 才能被 {@code BaseRepositoryImpl.buildService(Project.class)} 命中。
 * <p>
 * 实际业务逻辑在 {@link WorkstationProjectServiceImpl},此 ServiceImpl 仅供
 * {@code BaseRepositoryImpl} 通过 SpringUtil.getBean 注入。
 *
 * @author lja
 * @since 2026-08-27
 */
@Service
@DS(DB.CS)
public class ProjectServiceImpl extends ServiceImpl<ProjectMapper, Project> {
}