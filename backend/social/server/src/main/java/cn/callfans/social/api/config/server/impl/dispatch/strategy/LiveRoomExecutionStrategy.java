package cn.callfans.social.api.config.server.impl.dispatch.strategy;

import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import cn.callfans.social.api.config.api.service.dispatch.EventExecutionStrategy;
import cn.callfans.social.api.config.api.service.dispatch.StrategyContext;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class LiveRoomExecutionStrategy implements EventExecutionStrategy {

    @Resource
    private EventStrategyRepository eventStrategyRepository;

    @Resource
    private BehaviorStrategyExecutor behaviorStrategyExecutor;

    @Resource
    private ContentStrategyExecutor contentStrategyExecutor;

    @Resource
    private RiskStrategyExecutor riskStrategyExecutor;

    @Resource
    private WaterLevelTaskManager waterLevelTaskManager;

    @Override
    public void execute(DispatchEvent event, DispatchProject project) {
        StrategyContext context = buildContext(event, project);

        behaviorStrategyExecutor.execute(context);
        riskStrategyExecutor.execute(context);

        mergeStrategyParams(event, context);

        waterLevelTaskManager.startMonitoring(project.getId());

        log.info("直播间水位策略执行完成, eventId={}, projectId={}",
                event.getId(), project.getId());
    }

    private void mergeStrategyParams(DispatchEvent event, StrategyContext context) {
    }



    @Override
    public boolean supports(DispatchEvent event, DispatchProject project) {
        return project.getBusiness() != null && project.getBusiness().isLiveRoomLike();
    }

    private StrategyContext buildContext(DispatchEvent event, DispatchProject project) {
        StrategyContext context = new StrategyContext();
        context.setEvent(event);
        context.setProject(project);

        List<EventStrategy> strategies = eventStrategyRepository.getService().list(
                new LambdaQueryWrapper<EventStrategy>()
                        .eq(EventStrategy::getEventId, event.getId()));
        if (CollUtil.isNotEmpty(strategies)) {
            context.setStrategies(strategies);
        }

        return context;
    }
}
