package cn.callfans.mobile.server.impl.notice.mapper;

import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 通知归档清理：物理删除过期数据，避免表无限增长。
 */
@Mapper
@DS(DB.CS)
public interface NoticeArchiveMapper {

    @Delete("DELETE FROM mobile_notice_event WHERE create_time < #{deadline}")
    int deleteEventsBefore(@Param("deadline") LocalDateTime deadline);

    @Update("UPDATE mobile_notice SET deleted = 1, update_time = NOW() "
            + "WHERE status IN ('RESOLVED','IGNORED') AND update_time < #{deadline} AND deleted = 0")
    int deleteClosedBefore(@Param("deadline") LocalDateTime deadline);

    @Update("UPDATE mobile_notice SET deleted = 1, update_time = NOW() "
            + "WHERE status = 'ACTIVE' AND last_at < #{deadline} AND deleted = 0")
    int deleteStaleActiveBefore(@Param("deadline") LocalDateTime deadline);

    @Delete("DELETE FROM mobile_notice_recipient WHERE notice_id NOT IN (SELECT id FROM mobile_notice)")
    int deleteOrphanRecipients();
}