package cn.callfans.admin.social.controller.admin.template;

import cn.callfans.commons.annotation.DataScope;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.template.TemplateExecutionRecordPageDTO;
import cn.callfans.social.api.config.api.vo.template.TemplateExecNowDetailVO;
import cn.callfans.social.api.config.api.vo.template.TemplateExecutionRecordDetailVO;
import cn.callfans.social.api.config.api.vo.template.TemplateExecutionRecordVO;
import cn.callfans.social.api.config.api.service.ITemplateExecutionRecordService;
import com.baomidou.mybatisplus.core.metadata.IPage;
import jakarta.annotation.Resource;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * 模板执行记录前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/template/executionRecord")
public class TemplateExecutionRecordController {

    @Resource
    private ITemplateExecutionRecordService templateExecutionRecordService;


    /**
     * 模板执行记录分页查询
     * @param templateExecutionRecordPageDTO 分页参数
     * @return 结果
     */
    @DataScope
    @PostMapping("/page")
    public AjaxResult<IPage<TemplateExecutionRecordVO>> findPage(@Validated @RequestBody TemplateExecutionRecordPageDTO templateExecutionRecordPageDTO) {
        IPage<TemplateExecutionRecordVO> page = templateExecutionRecordService.findPage(templateExecutionRecordPageDTO);
        return AjaxResult.success(page);
    }

    /**
     * 获取当前模板执行情况
     *
     * @param tempId 模板ID
     * @return 当前模板执行详情
     */
    @GetMapping("/now/{tempId}")
    public AjaxResult<TemplateExecNowDetailVO> now(@PathVariable String tempId) {
        return AjaxResult.success(templateExecutionRecordService.getNow(tempId));
    }

    /**
     * 删除执行记录
     *
     * @param recordId 执行记录ID
     * @return 删除结果
     */
    @DeleteMapping("/del/{recordId}")
    public AjaxResult delete(@PathVariable String recordId) {
        return AjaxResult.success(templateExecutionRecordService.removeById(recordId));
    }

    /**
     * 获取执行记录详情
     *
     * @param recordId 执行记录ID
     * @return 执行记录详情
     */
    @GetMapping("/detail/{recordId}")
    public AjaxResult<TemplateExecutionRecordDetailVO> detail(@PathVariable String recordId) {
        return AjaxResult.success(templateExecutionRecordService.getDetail(recordId));
    }
}
