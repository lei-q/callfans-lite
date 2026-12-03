package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.AiPluginGroup;
import cn.callfans.social.api.config.server.mapper.AiPluginGroupMapper;
import cn.callfans.social.api.config.api.service.IAiPluginGroupService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class AiPluginGroupServiceImpl extends ServiceImpl<AiPluginGroupMapper, AiPluginGroup> implements IAiPluginGroupService {
}
