package cn.callfans.social.api.config.api.service.template;

import cn.callfans.social.api.config.api.dto.template.*;
import cn.callfans.social.api.config.api.vo.template.TemplateAddVO;
import cn.callfans.social.api.config.api.vo.template.TemplateLibraryVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

public interface TemplateService {

    /**
     * 模板库分页查询
     * @param templateLibraryPageDTO 查询条件
     * @return 结果
     */
    Page<TemplateLibraryVO> findPage(TemplateLibraryPageDTO templateLibraryPageDTO);

    /**
     * 批量删除模板库
     * @param templateLibraryDelDTO 参数
     */
    void deleteTemplateLibrary(TemplateLibraryDelDTO templateLibraryDelDTO);

    /**
     * 批量修改模板库状态-开启
     * @param templateLibraryUpdateBatchStatusDTO 修改条件
     */
    void openBatchStatus(TemplateLibraryUpdateBatchStatusDTO templateLibraryUpdateBatchStatusDTO);

    /**
     * 批量修改模板库状态-关闭
     * @param templateLibraryUpdateBatchStatusDTO 修改条件
     */
    void closeBatchStatus(TemplateLibraryUpdateBatchStatusDTO templateLibraryUpdateBatchStatusDTO);

    /**
     * 新增模板库
     * @param templateLibrarySaveDTO 新增条件
     */
    TemplateAddVO saveTemplateLibrary(TemplateLibrarySaveDTO templateLibrarySaveDTO);

    /**
     * 根据id查询模板库
     * @param id id
     * @return 结果
     */
    TemplateLibraryVO getTemplateLibraryById(String id);

    /**
     * 修改模板库
     * @param templateLibraryUpdateDTO 修改条件
     */
    TemplateAddVO updateTemplateLibraryById(TemplateLibraryUpdateDTO templateLibraryUpdateDTO);

    /**
     * 执行模板
     * @param templateLibraryExecuteDTO 执行条件
     */
    void executeTemplate(TemplateLibraryExecuteDTO templateLibraryExecuteDTO);

    /**
     * 取消模板库执行
     * @param templateId
     */
    void cancelTempTask(String templateId);
}
