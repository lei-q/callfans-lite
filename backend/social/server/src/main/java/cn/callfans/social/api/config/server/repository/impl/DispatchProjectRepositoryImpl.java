package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchProjectRepositoryImpl extends BaseRepositoryImpl<DispatchProject> implements DispatchProjectRepository {
    @Override
    public BaseMapper<DispatchProject> getMapper() {
        return buildMapper(DispatchProject.class);
    }

    @Override
    public IService<DispatchProject> getService() {
        return buildService(DispatchProject.class);
    }
}
