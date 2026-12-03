package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.dto.template.TemplateExecutionRecordPageDTO;
import cn.callfans.social.api.config.api.vo.template.TemplateExecNowDetailVO;
import cn.callfans.social.api.config.api.vo.template.TemplateExecutionRecordDetailVO;
import cn.callfans.social.api.config.api.vo.template.TemplateExecutionRecordVO;
import cn.callfans.social.api.config.api.entities.TemplateExecutionRecord;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;

public interface ITemplateExecutionRecordService extends IService<TemplateExecutionRecord> {
    /**
     * 模板库记录分页查询
     * @param templateExecutionRecordPageDTO 模板库记录分页查询参数
     * @return 结果
     */
    IPage<TemplateExecutionRecordVO> findPage(TemplateExecutionRecordPageDTO templateExecutionRecordPageDTO);

    /**
     * 获取任务执行详情
     * @param id
     * @return
     */
    TemplateExecutionRecordDetailVO getDetail(String id);

    /**
     * 获取当前在执行结果
     * @param templateId
     * @return
     */
    TemplateExecNowDetailVO getNow(String templateId);
}
