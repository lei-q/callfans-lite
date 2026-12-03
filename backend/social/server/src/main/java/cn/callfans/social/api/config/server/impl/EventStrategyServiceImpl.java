package cn.callfans.social.api.config.server.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.service.IEventStrategyService;
import cn.callfans.social.api.config.server.mapper.EventStrategyMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class EventStrategyServiceImpl extends ServiceImpl<EventStrategyMapper, EventStrategy> implements IEventStrategyService {
}
