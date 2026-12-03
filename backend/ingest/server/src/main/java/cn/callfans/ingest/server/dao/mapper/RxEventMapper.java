package cn.callfans.ingest.server.dao.mapper;

import cn.callfans.ingest.server.dao.entity.RxEventDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 事件明细表 Mapper
 */
@Mapper
public interface RxEventMapper extends BaseMapper<RxEventDO> {

    /**
     * 批量查询哪些 event_id 已存在（用于 duplicates 判定）
     */
    @Select("<script>SELECT event_id FROM rx_event WHERE event_id IN " +
            "<foreach collection='eventIds' item='eid' open='(' separator=',' close=')'>#{eid}</foreach>" +
            "</script>")
    List<String> findExistingEventIds(@Param("eventIds") List<String> eventIds);

    /**
     * 分批删除过期事件（每次最多 limit 条，避免大事务锁表）
     */
    // SQL 在 mapper/ingest/RxEventMapper.xml（MySQL 与 SQLite 各一份，见 databaseId）
    int deleteExpired(@Param("cutoff") LocalDateTime cutoff, @Param("limit") int limit);

    /**
     * 统计过期事件条数
     */
    @Select("SELECT COUNT(*) FROM rx_event WHERE created_at < #{cutoff}")
    long countExpired(@Param("cutoff") LocalDateTime cutoff);

    /**
     * 查某设备某应用最近的事件（角标明细抽屉）
     */
    @Select("SELECT * FROM rx_event WHERE device_id = #{deviceId} AND source_app = #{appPackage} " +
            "ORDER BY event_ts DESC LIMIT #{limit}")
    List<RxEventDO> selectRecentByDeviceApp(@Param("deviceId") String deviceId,
                                            @Param("appPackage") String appPackage,
                                            @Param("limit") int limit);

    /**
     * 按平台设备 ID 查某应用最近的事件（一个平台设备可能对应多个采集端 32 位 hex ID，
     * 例如重装 App 后重新生成，所以这里走 rx_device 映射取并集）
     */
    @Select("SELECT e.* FROM rx_event e JOIN rx_device d ON d.device_id = e.device_id " +
            "WHERE d.platform_device_id = #{platformDeviceId} AND e.source_app = #{appPackage} " +
            "ORDER BY e.event_ts DESC LIMIT #{limit}")
    List<RxEventDO> selectRecentByPlatformDeviceApp(@Param("platformDeviceId") Long platformDeviceId,
                                                    @Param("appPackage") String appPackage,
                                                    @Param("limit") int limit);

    /**
     * 未读消息列表：{@code acked_at IS NULL} 且排除常驻/群汇总（与未读统计口径一致）。
     *
     * @param ingestDeviceIds 采集端 32 位 hex 设备 ID 集合，空 = 不限设备
     * @param appPackage      包名，null = 不限应用
     */
    @Select("<script>" +
            "SELECT e.*, d.platform_device_id AS platform_device_id " +
            "FROM rx_event e LEFT JOIN rx_device d ON d.device_id = e.device_id " +
            "WHERE e.acked_at IS NULL " +
            "  AND (e.is_ongoing IS NULL OR e.is_ongoing = 0) " +
            "  AND (e.is_group_summary IS NULL OR e.is_group_summary = 0) " +
            "<if test='appPackage != null'> AND e.source_app = #{appPackage}</if>" +
            "<if test='ingestDeviceIds != null and ingestDeviceIds.size() > 0'> AND e.device_id IN " +
            "<foreach collection='ingestDeviceIds' item='it' open='(' separator=',' close=')'>#{it}</foreach></if>" +
            " ORDER BY e.event_ts DESC LIMIT #{limit}" +
            "</script>")
    List<RxEventDO> selectUnreadMessages(@Param("ingestDeviceIds") List<String> ingestDeviceIds,
                                        @Param("appPackage") String appPackage,
                                        @Param("limit") int limit);

    /** 未读消息总数（与 {@link #selectUnreadMessages} 同条件） */
    @Select("<script>" +
            "SELECT COUNT(*) FROM rx_event e " +
            "WHERE e.acked_at IS NULL " +
            "  AND (e.is_ongoing IS NULL OR e.is_ongoing = 0) " +
            "  AND (e.is_group_summary IS NULL OR e.is_group_summary = 0) " +
            "<if test='appPackage != null'> AND e.source_app = #{appPackage}</if>" +
            "<if test='ingestDeviceIds != null and ingestDeviceIds.size() > 0'> AND e.device_id IN " +
            "<foreach collection='ingestDeviceIds' item='it' open='(' separator=',' close=')'>#{it}</foreach></if>" +
            "</script>")
    long countUnreadMessages(@Param("ingestDeviceIds") List<String> ingestDeviceIds,
                             @Param("appPackage") String appPackage);

    /** 查这批消息里仍未读的行（用于按 (device, app) 分组扣减未读统计） */
    @Select("<script>" +
            "SELECT event_id, device_id, source_app FROM rx_event WHERE acked_at IS NULL AND event_id IN " +
            "<foreach collection='eventIds' item='it' open='(' separator=',' close=')'>#{it}</foreach>" +
            "</script>")
    List<RxEventDO> selectUnackedByIds(@Param("eventIds") List<String> eventIds);

    /**
     * 标记已读（幂等：只更新未读行）。
     *
     * @return 实际标记的条数
     */
    @Update("<script>" +
            "UPDATE rx_event SET acked_at = #{now} WHERE acked_at IS NULL AND event_id IN " +
            "<foreach collection='eventIds' item='it' open='(' separator=',' close=')'>#{it}</foreach>" +
            "</script>")
    int ackByIds(@Param("eventIds") List<String> eventIds, @Param("now") LocalDateTime now);

    /**
     * 订阅范围一键已读：设备集合为空表示不限设备。
     *
     * @return 实际标记的条数
     */
    @Update("<script>" +
            "UPDATE rx_event SET acked_at = #{now} WHERE acked_at IS NULL " +
            "  AND (is_ongoing IS NULL OR is_ongoing = 0) " +
            "  AND (is_group_summary IS NULL OR is_group_summary = 0) " +
            "<if test='appPackage != null'> AND source_app = #{appPackage}</if>" +
            "<if test='ingestDeviceIds != null and ingestDeviceIds.size() > 0'> AND device_id IN " +
            "<foreach collection='ingestDeviceIds' item='it' open='(' separator=',' close=')'>#{it}</foreach></if>" +
            "</script>")
    int ackAll(@Param("ingestDeviceIds") List<String> ingestDeviceIds,
               @Param("appPackage") String appPackage,
               @Param("now") LocalDateTime now);
}
