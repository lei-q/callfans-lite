package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.AiPlugin;
import cn.callfans.social.api.config.server.mapper.AiPluginMapper;
import cn.callfans.social.api.config.api.service.IAiPluginService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class AiPluginServiceImpl extends ServiceImpl<AiPluginMapper, AiPlugin> implements IAiPluginService {
}
