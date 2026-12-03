package cn.callfans.social.api.config.server;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.ScriptFlow;
import cn.callfans.social.api.config.api.service.IScriptFlowService;
import cn.callfans.social.api.config.server.mapper.ScriptFlowMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class ScriptFlowServiceImpl extends ServiceImpl<ScriptFlowMapper, ScriptFlow> implements IScriptFlowService {
}
