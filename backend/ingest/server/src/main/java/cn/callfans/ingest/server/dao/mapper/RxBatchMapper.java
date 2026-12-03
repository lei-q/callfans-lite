package cn.callfans.ingest.server.dao.mapper;

import cn.callfans.ingest.server.dao.entity.RxBatchDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

/**
 * 批次表 Mapper — 幂等抢占 + 结果快照重放
 */
@Mapper
public interface RxBatchMapper extends BaseMapper<RxBatchDO> {

    /**
     * 按设备 + 批次指纹查已存在批次（唯一键 uk_device_fingerprint）
     */
    @Select("SELECT * FROM rx_batch WHERE device_id = #{deviceId} AND fingerprint = #{fingerprint} LIMIT 1")
    RxBatchDO selectByFingerprint(@Param("deviceId") String deviceId,
                                  @Param("fingerprint") String fingerprint);

    /**
     * 分批删除过期批次（每次最多 limit 条）
     */
    // SQL 在 mapper/ingest/RxBatchMapper.xml（MySQL 与 SQLite 各一份，见 databaseId）
    int deleteExpired(@Param("cutoff") LocalDateTime cutoff, @Param("limit") int limit);

    /**
     * 统计过期批次条数
     */
    @Select("SELECT COUNT(*) FROM rx_batch WHERE received_at < #{cutoff}")
    long countExpired(@Param("cutoff") LocalDateTime cutoff);
}
