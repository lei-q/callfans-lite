package cn.callfans.social.api.config.server.mapper.workstation;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.workstation.Project;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 项目 Mapper(干净的 BaseMapper)。
 *
 * @author lja
 * @since 2026-08-27
 */
@Mapper
@DS(DB.CS)
public interface ProjectMapper extends BaseMapper<Project> {
}