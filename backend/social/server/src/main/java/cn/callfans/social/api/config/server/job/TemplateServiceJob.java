package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.dto.template.TemplateLibraryExecuteDTO;
import cn.callfans.social.api.config.api.service.template.TemplateService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class TemplateServiceJob {

    @Resource
    private TemplateService templateService;

    @XxlJob(value = "TemplateExecute")
    public void execute() {
        log.info("开始执行comfyUi");
        String templateId = XxlJobHelper.getJobParam();
        TemplateLibraryExecuteDTO templateLibraryExecuteDTO = new TemplateLibraryExecuteDTO();
        templateLibraryExecuteDTO.setTemplateId(templateId);
        templateService.executeTemplate(templateLibraryExecuteDTO);
    }
}
