package cn.callfans.ingest.server.dao.mapper;

import cn.callfans.ingest.server.dao.entity.RxHeartbeatDailyDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 心跳日汇总 Mapper
 */
@Mapper
public interface RxHeartbeatDailyMapper extends BaseMapper<RxHeartbeatDailyDO> {

    /**
     * 当天存在则累加，不存在则 insert（ON DUPLICATE KEY UPDATE）
     * 简化为单 update + insert 的 Java 层事务处理，这里提供原子 update
     */
    // SQL 在 mapper/ingest/RxHeartbeatDailyMapper.xml（MySQL 与 SQLite 各一份，见 databaseId）
    int upsertDaily(@Param("deviceId") String deviceId,
                    @Param("day") LocalDate day,
                    @Param("now") LocalDateTime now,
                    @Param("snapshotJson") String snapshotJson);
}
