package cn.callfans.admin.social.controller.admin.tag;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.service.tag.TaskTagCoreService;
import cn.callfans.social.api.config.api.vo.tag.TaskTagVO;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 任务标签控制器
 *
 * @author lijingao
 */
@RequestMapping("/social/tag")
@RestController
public class TaskTagController {

    @Resource
    private TaskTagCoreService taskTagCoreService;

    /**
     * 查询任务标签集合
     *
     * @return 任务标签VO列表
     */
    @GetMapping("/list")
    public AjaxResult<List<TaskTagVO>> listTaskTag() {
        List<TaskTagVO> taskTagVOList = taskTagCoreService.listTaskTag();
        return AjaxResult.success(taskTagVOList);
    }
}
