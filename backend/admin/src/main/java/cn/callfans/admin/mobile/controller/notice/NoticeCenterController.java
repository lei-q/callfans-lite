package cn.callfans.admin.mobile.controller.notice;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticePageParam;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.mobile.api.service.notice.vo.NoticeItemVO;
import cn.callfans.mobile.api.service.notice.vo.NoticePageVO;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;

/**
 * 站内通知中心客户接口。
 *
 * <p>/report 供内部调用；配置 notice.report-token 后才校验 X-Notice-Token。</p>
 */
@RestController
@RequestMapping("/mcc/api/notice")
public class NoticeCenterController {

    private static final String NOTICE_UNAVAILABLE = "通知不存在或无权查看，请刷新通知列表";

    @Resource
    private INoticeCenterService noticeCenterService;

    @Value("${notice.report-token:}")
    private String reportToken;

    @PostMapping({"/report", "/report/"})
    public AjaxResult<Void> report(@RequestBody NoticeReportParam param,
                                   @RequestHeader(value = "X-Notice-Token", required = false) String token) {
        if (StringUtils.isNotBlank(reportToken) && !StringUtils.equals(reportToken, token)) {
            return AjaxResult.error("无效的通知上报凭证");
        }
        noticeCenterService.report(param);
        return AjaxResult.success();
    }

    @GetMapping({"/page", "/page/"})
    public AjaxResult<NoticePageVO> page(NoticePageParam param) {
        return AjaxResult.success(noticeCenterService.page(currentUserId(), param));
    }

    @GetMapping({"/count", "/count/"})
    public AjaxResult<java.util.Map<String, Object>> count() {
        java.util.Map<String, Long> tabs = noticeCenterService.tabCounts(currentUserId());
        long total = tabs.getOrDefault("badge", 0L);
        return AjaxResult.success(java.util.Map.of(
                "total", total,
                "display", total > 9 ? "9+" : String.valueOf(total),
                "all", tabs.getOrDefault("all", 0L),
                "unread", tabs.getOrDefault("unread", 0L),
                "read", tabs.getOrDefault("read", 0L)));
    }

    @GetMapping({"/detail/{noticeId}", "/detail/{noticeId}/"})
    public AjaxResult<NoticeItemVO> detail(@PathVariable Long noticeId) {
        NoticeItemVO detail = noticeCenterService.detail(currentUserId(), noticeId);
        if (detail == null) {
            return AjaxResult.error(NOTICE_UNAVAILABLE);
        }
        return AjaxResult.success(detail);
    }

    @PutMapping({"/read/{noticeId}", "/read/{noticeId}/"})
    public AjaxResult<Void> read(@PathVariable Long noticeId) {
        return noticeCenterService.markRead(currentUserId(), noticeId)
                ? AjaxResult.success() : AjaxResult.error(NOTICE_UNAVAILABLE);
    }

    @PutMapping({"/read-all", "/read-all/"})
    public AjaxResult<Void> readAll() {
        noticeCenterService.markAllRead(currentUserId());
        return AjaxResult.success();
    }

    @PutMapping({"/ignore/{noticeId}", "/ignore/{noticeId}/"})
    public AjaxResult<Void> ignore(@PathVariable Long noticeId) {
        return noticeCenterService.ignore(currentUserId(), noticeId)
                ? AjaxResult.success() : AjaxResult.error(NOTICE_UNAVAILABLE);
    }

    private String currentUserId() {
        return Objects.requireNonNull(SecurityUtils.getLoginUser()).getUserId().toString();
    }
}
