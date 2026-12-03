package cn.callfans.admin.social.controller.admin.insertion;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.insertion.ImportDataTaskPageDTO;
import cn.callfans.social.api.config.api.service.insertion.ImportDataTaskCoreService;
import cn.callfans.social.api.config.api.vo.insertion.ImportDataTaskVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.*;

/**
 * 导入数据任务前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/import-task")
public class ImportDataTaskController {

    @Resource
    private ImportDataTaskCoreService importDataTaskCoreService;

    /**
     * 分页查询导入任务
     *
     * @param dto 查询参数
     * @return 结果
     */
    @PostMapping("/page")
    public AjaxResult<Page<ImportDataTaskVO>> findImportTaskPage(@RequestBody ImportDataTaskPageDTO dto) {
        Page<ImportDataTaskVO> page = importDataTaskCoreService.findImportTaskPage(dto);
        return AjaxResult.success(page);
    }

    /**
     * 下载分析报告
     *
     * @param taskId 任务ID
     * @param response 响应
     */
    @GetMapping("/download/{taskId}")
    public void downloadAnalysisReport(@PathVariable("taskId") String taskId, HttpServletResponse response) {
        importDataTaskCoreService.downloadAnalysisReport(taskId, response);
    }

}
