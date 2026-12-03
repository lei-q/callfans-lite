package cn.callfans.admin.social.controller.admin.template;

import cn.callfans.commons.annotation.DataScope;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.template.*;
import cn.callfans.social.api.config.api.service.template.TemplateService;
import cn.callfans.social.api.config.api.vo.template.TemplateAddVO;
import cn.callfans.social.api.config.api.vo.template.TemplateLibraryVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;



/**
 * 模板库前端控制器
 *
 * @author lijingao
 */
@RestController
@RequestMapping("/social/template")
@Slf4j
public class TemplateLibraryController {

    @Resource
    private TemplateService templateService;

    /**
     * 模板库列表分页
     *
     * @param templateLibraryPageDTO 查询条件
     * @return 结果
     */
    @DataScope
    @PostMapping("/page")
    public AjaxResult<Page<TemplateLibraryVO>> findPage(@RequestBody TemplateLibraryPageDTO templateLibraryPageDTO) {
        Page<TemplateLibraryVO> page = templateService.findPage(templateLibraryPageDTO);
        return AjaxResult.success(page);
    }

    /**
     * 批量删除模板库
     *
     * @param templateLibraryDelDTO 参数
     * @return 结果
     */
    @DeleteMapping("/del")
    public AjaxResult<?> deleteTemplateLibrary(@RequestBody TemplateLibraryDelDTO templateLibraryDelDTO) {
        templateService.deleteTemplateLibrary(templateLibraryDelDTO);
        return AjaxResult.success();
    }

    /**
     * 批量启用模板库 0禁用 1启用
     *
     * @param templateLibraryUpdateBatchStatusDTO 参数
     * @return 结果
     */
    @PostMapping("/enable")
    public AjaxResult<?> openBatchStatus(@RequestBody TemplateLibraryUpdateBatchStatusDTO templateLibraryUpdateBatchStatusDTO) {
        templateService.openBatchStatus(templateLibraryUpdateBatchStatusDTO);
        return AjaxResult.success();
    }

    /**
     * 批量禁用模板库
     *
     * @param templateLibraryUpdateBatchStatusDTO 参数
     * @return 结果
     */
    @PostMapping("/disable")
    public AjaxResult<?> closeBatchStatus(@RequestBody TemplateLibraryUpdateBatchStatusDTO templateLibraryUpdateBatchStatusDTO) {
        templateService.closeBatchStatus(templateLibraryUpdateBatchStatusDTO);
        return AjaxResult.success();
    }

    /**
     * 新增模板库
     *
     * @param templateLibrarySaveDTO 参数
     * @return 结果
     */
    @PostMapping("/add")
    public AjaxResult<TemplateAddVO> saveTemplateLibrary(@Valid @RequestBody TemplateLibrarySaveDTO templateLibrarySaveDTO) {
        TemplateAddVO templateAddVO = templateService.saveTemplateLibrary(templateLibrarySaveDTO);
        return AjaxResult.success(templateAddVO);
    }

    /**
     * 根据id查询模板库
     *
     * @param id id
     * @return 结果
     */
    @GetMapping("/{id}")
    public AjaxResult<TemplateLibraryVO> getTemplateLibraryById(@PathVariable("id") String id) {
        TemplateLibraryVO templateLibraryVO = templateService.getTemplateLibraryById(id);
        return AjaxResult.success(templateLibraryVO);
    }

    /**
     * 修改模板库
     *
     * @param templateLibraryUpdateDTO 参数
     * @return 结果
     */
    @PutMapping("/update")
    public AjaxResult<TemplateAddVO> updateTemplateLibraryById(@Valid @RequestBody TemplateLibraryUpdateDTO templateLibraryUpdateDTO) {
        TemplateAddVO templateAddVO = templateService.updateTemplateLibraryById(templateLibraryUpdateDTO);
        return AjaxResult.success(templateAddVO);
    }

    /**
     * 执行模板库
     *
     * @param templateLibraryExecuteDTO 参数
     * @return 结果
     */
    @PostMapping("/execute")
    public AjaxResult<?> executeTemplate(@RequestBody TemplateLibraryExecuteDTO templateLibraryExecuteDTO) {
        templateService.executeTemplate(templateLibraryExecuteDTO);
        return AjaxResult.success();
    }

    /**
     * 取消任务
     *
     * @param tempId 模板任务id
     * @return 操作结果
     */
    @PutMapping("/cancel/{tempId}")
    public AjaxResult cancel(@PathVariable String tempId) {
        templateService.cancelTempTask(tempId);
        return AjaxResult.success();
    }
}
