package cn.callfans.social.api.config.server.job;

import cn.callfans.mobile.server.impl.notice.mapper.NoticeArchiveMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 通知归档清理：
 * <ul>
 *   <li>事件 90 天</li>
 *   <li>已关闭通知 30 天</li>
 *   <li>未处理但 90 天未再发生的通知</li>
 * </ul>
 */
@Slf4j
@Component
public class NoticeArchiveJob {

    @Resource
    private NoticeArchiveMapper archiveMapper;

    @Scheduled(cron = "${notice.archive-cron:0 0 3 * * ?}")
    public void archive() {
        LocalDateTime now = LocalDateTime.now();
        try {
            int events = archiveMapper.deleteEventsBefore(now.minusDays(90));
            int closed = archiveMapper.deleteClosedBefore(now.minusDays(30));
            int stale = archiveMapper.deleteStaleActiveBefore(now.minusDays(90));
            int orphans = archiveMapper.deleteOrphanRecipients();
            log.info("通知归档完成, events={}, closed={}, stale={}, orphans={}",
                    events, closed, stale, orphans);
        } catch (Exception e) {
            log.warn("通知归档失败", e);
        }
    }
}