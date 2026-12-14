package cn.callfans.social.api.config.server.job;

import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.social.api.config.api.entities.DispatchCommentRecord;
import cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchCommentRecordRepository;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * N8 占位：未接入「新内容收到评论」的入站采集数据源。
 *
 * <p>当前扫描的是 social_dispatch_comment_record 的评论派单失败，语义与文档不符；
 * 因此默认通过 notice.n8.enabled=false 关闭，切勿在生产开启。</p>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "notice.n8", name = "enabled", havingValue = "true")
public class NoticeN8ScanJob {

    private static final DateTimeFormatter HOUR_FMT = DateTimeFormatter.ofPattern("yyyyMMddHH");

    @Resource
    private DispatchCommentRecordRepository commentRecordRepository;

    @Resource
    private INoticeCenterService noticeCenterService;

    @Scheduled(cron = "${notice.n8-scan-cron:0 */10 * * * ?}")
    public void scanCommentRecords() {
        LocalDateTime since = LocalDateTime.now().minusHours(2);

        List<DispatchCommentRecord> failed = commentRecordRepository.getService().list(
                new LambdaQueryWrapper<DispatchCommentRecord>()
                        .eq(DispatchCommentRecord::getStatus, CommentRecordStatusEnum.FAIL)
                        .ge(DispatchCommentRecord::getUpdateTime, since)
                        .last("LIMIT 500"));

        Map<Long, List<DispatchCommentRecord>> byProject = new LinkedHashMap<>();
        for (DispatchCommentRecord record : failed) {
            if (record.getProjectId() == null) continue;
            byProject.computeIfAbsent(record.getProjectId(), k -> new java.util.ArrayList<>()).add(record);
        }
        byProject.forEach(this::reportFailed);

        // 成功记录 → resolve 对应项目当前窗口
        List<DispatchCommentRecord> success = commentRecordRepository.getService().list(
                new LambdaQueryWrapper<DispatchCommentRecord>()
                        .eq(DispatchCommentRecord::getStatus, CommentRecordStatusEnum.SUCCESS)
                        .ge(DispatchCommentRecord::getUpdateTime, since)
                        .last("LIMIT 500"));
        for (DispatchCommentRecord record : success) {
            if (record.getProjectId() != null) {
                resolve(record.getProjectId());
            }
        }
    }

    private void reportFailed(Long projectId, List<DispatchCommentRecord> records) {
        DispatchCommentRecord first = records.get(0);
        NoticeReportParam param = new NoticeReportParam();
        param.setEventId("n8-comment-" + projectId + "-" + LocalDateTime.now().format(HOUR_FMT));
        param.setNoticeType("N8");
        param.setPhase("open");
        param.setStage(2);
        param.setLevel("AMBER");
        param.setTitle("评论任务执行失败");
        param.setImpactText("项目 " + projectId + " 最近 2 小时有 " + records.size()
                + " 条评论失败，例如：" + StringUtils.defaultIfBlank(first.getTopicName(), "-"));
        param.setActionText("查看评论任务");
        param.setBizType("project");
        param.setBizId(String.valueOf(projectId));
        param.setAggregationKey("N8:comment:" + projectId + ":" + LocalDateTime.now().format(HOUR_FMT));
        param.setReasonCode("COMMENT_FAIL");
        param.setBizLink("/Dispatch/Project");
        param.setBadge(true);
        Map<String, Object> filter = new java.util.HashMap<>();
        filter.put("projectId", projectId);
        filter.put("status", "FAIL");
        param.setFilterPayload(filter);
        noticeCenterService.report(param);
    }

    private void resolve(Long projectId) {
        try {
            NoticeReportParam param = new NoticeReportParam();
            param.setEventId("n8-comment-resolve-" + projectId + "-" + LocalDateTime.now().format(HOUR_FMT));
            param.setNoticeType("N8");
            param.setPhase("resolve");
            param.setAggregationKey("N8:comment:" + projectId + ":" + LocalDateTime.now().format(HOUR_FMT));
            param.setBizId(String.valueOf(projectId));
            noticeCenterService.report(param);
        } catch (Exception e) {
            log.warn("N8 resolve 失败, projectId={}", projectId, e);
        }
    }
}