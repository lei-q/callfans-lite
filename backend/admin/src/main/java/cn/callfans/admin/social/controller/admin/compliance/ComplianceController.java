package cn.callfans.admin.social.controller.admin.compliance;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.compliance.ComplianceCheckRequest;
import cn.callfans.social.api.config.api.dto.compliance.ComplianceFeedbackRequest;
import cn.callfans.social.api.config.api.dto.compliance.ComplianceReviewRequest;
import cn.callfans.social.api.config.api.entities.ComplianceFeedback;
import cn.callfans.social.api.config.api.service.IComplianceFeedbackService;
import cn.callfans.social.api.config.api.vo.compliance.ComplianceMatchResponse;
import cn.callfans.social.api.config.api.vo.compliance.ComplianceReviewResponse;
import cn.callfans.social.api.config.server.impl.compliance.ComplianceLexiconService;
import cn.callfans.social.api.config.server.impl.compliance.ComplianceReviewService;
import com.baomidou.mybatisplus.core.metadata.IPage;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内容合规审查 前端控制器
 *
 * @author Harman/Kardon
 * @since 2026-11-26
 */
@RestController
@RequestMapping("/social/compliance")
public class ComplianceController {

    @Resource
    private ComplianceLexiconService complianceLexiconService;

    @Resource
    private ComplianceReviewService complianceReviewService;

    @Resource
    private IComplianceFeedbackService complianceFeedbackService;

    /**
     * 词库匹配（第一层，确定性匹配）
     *
     * @param request 匹配入参
     * @return 匹配结果
     */
    @PostMapping("/match")
    public AjaxResult<ComplianceMatchResponse> match(@RequestBody ComplianceCheckRequest request) {
        return AjaxResult.success(complianceLexiconService.match(request));
    }

    /**
     * AI 语义复核（第二层）
     *
     * @param request 复核入参
     * @return 复核结果
     */
    @PostMapping("/review")
    public AjaxResult<ComplianceReviewResponse> review(@RequestBody ComplianceReviewRequest request) {
        return AjaxResult.success(complianceReviewService.review(request));
    }

    /**
     * 批量回传用户动作（采纳 / 忽略 / 误判）
     *
     * @param request 动作记录
     * @return 处理结果
     */
    @PostMapping("/feedback")
    public AjaxResult<Void> feedback(@RequestBody ComplianceFeedbackRequest request) {
        complianceFeedbackService.saveRecords(request == null ? null : request.getRecords());
        return AjaxResult.success();
    }

    /**
     * 分页查询用户动作，按 action 区分忽略与误判
     *
     * @param current  页码
     * @param size     每页条数
     * @param action   动作筛选
     * @param category 类别筛选
     * @return 分页结果
     */
    @GetMapping("/feedback/page")
    public AjaxResult<IPage<ComplianceFeedback>> feedbackPage(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String model,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String endTime) {
        return AjaxResult.success(complianceFeedbackService.pageQuery(
                current, size, action, category, type, model, keyword, startTime, endTime));
    }
}