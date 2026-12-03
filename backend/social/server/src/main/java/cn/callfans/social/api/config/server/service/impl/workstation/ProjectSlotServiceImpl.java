package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.workstation.ProjectSlot;
import cn.callfans.social.api.config.server.mapper.workstation.ProjectSlotMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

/**
 * ProjectSlot 的 ServiceImpl(供 BaseRepositoryImpl 查找)。
 * <p>
 * Bean 名必须为 {@code projectSlotEntityServiceImpl}。
 *
 * @author lja
 * @since 2026-08-27
 */
@Service
@DS(DB.CS)
public class ProjectSlotServiceImpl extends ServiceImpl<ProjectSlotMapper, ProjectSlot> {
}