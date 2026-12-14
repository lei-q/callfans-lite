package cn.callfans.mobile.server.impl.notice.mapper;

import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.entities.NoticeEventDO;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
@DS(DB.CS)
public interface NoticeEventMapper extends BaseMapper<NoticeEventDO> {

    /**
     * 幂等插入：event_id 已存在时返回 0。
     * <p>
     * Lite 另有 SQLite 单库模式，{@code INSERT IGNORE} 在 SQLite 不支持；
     * 改为 MySQL / SQLite 都能跑的 {@code INSERT ... SELECT ... WHERE NOT EXISTS}，
     * 并发下仍由 event_id 的唯一索引兜底。
     */
    @Insert("INSERT INTO mobile_notice_event "
            + "(id, event_id, notice_type, phase, payload, occurred_at, create_time) "
            + "SELECT #{id}, #{eventId}, #{noticeType}, #{phase}, #{payload}, #{occurredAt}, NOW() "
            + "WHERE NOT EXISTS (SELECT 1 FROM mobile_notice_event WHERE event_id = #{eventId})")
    int insertIgnore(@Param("id") Long id,
                     @Param("eventId") String eventId,
                     @Param("noticeType") String noticeType,
                     @Param("phase") String phase,
                     @Param("payload") String payload,
                     @Param("occurredAt") java.time.LocalDateTime occurredAt);
}