package cn.callfans.social.api.config.server.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.service.IDispatchProjectService;
import cn.callfans.social.api.config.server.mapper.DispatchProjectMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchProjectServiceImpl extends ServiceImpl<DispatchProjectMapper, DispatchProject> implements IDispatchProjectService {
}
