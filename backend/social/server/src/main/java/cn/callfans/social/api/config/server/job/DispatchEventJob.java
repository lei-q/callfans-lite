package cn.callfans.social.api.config.server.job;

import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.server.impl.dispatch.EventExecutionService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class DispatchEventJob {

    @Resource
    private EventExecutionService eventExecutionService;

    @Resource
    private DispatchEventRepository dispatchEventRepository;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private CallfansJobService callfansJobService;

    @XxlJob("dispatchEventJob")
    public void execute() {
        String param = XxlJobHelper.getJobParam();
        log.info("dispatchEventJob 开始执行, param={}", param);

        if (param == null || param.isBlank()) {
            log.warn("dispatchEventJob 参数为空");
            return;
        }

        Long eventId = Long.valueOf(param);
        DispatchEvent event = dispatchEventRepository.getService().getById(eventId);
        if (event == null) {
            log.warn("dispatchEventJob 事件不存在, eventId={}", eventId);
            return;
        }

        // 检查项目状态，只有执行中的项目才执行事件
        DispatchProject project = dispatchProjectRepository.getService().getById(event.getProjectId());
        if (project == null || project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
            log.warn("dispatchEventJob 项目未开始或已结束, eventId={}, projectId={}, projectStatus={}",
                    eventId, event.getProjectId(), project != null ? project.getProjectStatus() : null);
            return;
        }

        // 触发事件执行
        eventExecutionService.executeEvent(eventId, EventTypeEnum.EVENT);

        // 触发后停止XXL-Job，防止下次调度
        if (event != null && event.getJobId() != null) {
            try {
                callfansJobService.stop(event.getJobId());
                log.info("XXL-Job已停止, eventId={}, jobId={}", eventId, event.getJobId());
            } catch (Exception e) {
                log.error("停止XXL-Job失败, eventId={}, jobId={}", eventId, event.getJobId(), e);
            }
        }
    }
}
