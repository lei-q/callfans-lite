package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.TaskTag;
import cn.callfans.social.api.config.server.mapper.TaskTagMapper;
import cn.callfans.social.api.config.api.service.ITaskTagService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class TaskTagServiceImpl extends ServiceImpl<TaskTagMapper, TaskTag> implements ITaskTagService {
}
