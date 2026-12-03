package cn.callfans.admin.social.controller.admin.task;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.task.SystemTaskLogPageDTO;
import cn.callfans.social.api.config.api.dto.task.TaskCancelDTO;
import cn.callfans.social.api.config.api.vo.task.SystemTaskLogPageVO;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 任务日志前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/task/log")
public class SystemTaskLogController {
    @Resource
    private ISystemTaskLogService systemTaskLogService;

    /**
     * 根据id查询任务分页
     *
     * @param systemTaskLogPageDTO 查询参数
     * @return 结果
     */
    @PostMapping
    public AjaxResult<Page<SystemTaskLogPageVO>> queryTaskPageByTaskId(@RequestBody SystemTaskLogPageDTO systemTaskLogPageDTO) {
        Page<SystemTaskLogPageVO> page = systemTaskLogService.queryTaskPageByTaskId(systemTaskLogPageDTO);
        return AjaxResult.success(page);
    }

    /**
     * 取消任务
     *
     * @param taskCancelDTO 任务参数
     * @return 结果
     */
    @PostMapping("/cancel")
    public AjaxResult<?> cancelTask(@RequestBody TaskCancelDTO taskCancelDTO) {
        systemTaskLogService.cancelTask(taskCancelDTO);
        return AjaxResult.success();
    }
}
