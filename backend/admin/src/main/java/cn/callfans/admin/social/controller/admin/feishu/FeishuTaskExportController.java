package cn.callfans.admin.social.controller.admin.feishu;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.social.api.config.api.dto.feishu.FeishuExportProgressVO;
import cn.callfans.social.api.config.api.dto.feishu.FeishuExportRequestDTO;
import cn.callfans.social.api.config.api.service.feishu.FeishuExportService;
import cn.callfans.social.api.config.server.utils.LocaleUtils;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 任务数据导出到飞书多维表格控制器。
 */
@RestController
@RequestMapping("/social/task/feishu/export")
public class FeishuTaskExportController {

    @Resource
    private FeishuExportService feishuExportService;

    /**
     * 启动异步导出，返回任务 id 供前端轮询进度
     */
    @PostMapping
    public AjaxResult<String> startExport(@RequestBody FeishuExportRequestDTO request, HttpServletRequest servletRequest) {
        // 同步校验阶段的提示语按前端语言输出，异步任务内部会再次设置该语言
        LocaleContextHolder.setLocale(
                LocaleUtils.resolve(request.getLocale(), servletRequest.getHeader("Accept-Language")));
        String jobId = feishuExportService.startExport(request, SecurityUtils.getUserId());
        // 注意：AjaxResult.success(String) 会把入参当成 msg，这里必须用 success(msg, data)
        return AjaxResult.success("操作成功", jobId);
    }

    /**
     * 查询导出进度
     */
    @GetMapping("/{jobId}")
    public AjaxResult<FeishuExportProgressVO> getProgress(@PathVariable("jobId") String jobId,
                                                          HttpServletRequest servletRequest) {
        LocaleContextHolder.setLocale(
                LocaleUtils.fromAcceptLanguage(servletRequest.getHeader("Accept-Language")));
        return AjaxResult.success(feishuExportService.getProgress(jobId, SecurityUtils.getUserId()));
    }
}