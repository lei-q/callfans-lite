package cn.callfans.ingest.server.dao.mapper;

import cn.callfans.ingest.server.dao.entity.RxNotifyAlertStatDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 设备通知未读统计 Mapper
 *
 * <p>所有写操作都是单行/单语句原子更新，不依赖分布式锁：
 * 增量用 upsert，消除用 {@code acked_count = total_count}，两者顺序无关。</p>
 *
 * <p><b>两套设备 ID</b>：统计行自身只认采集端 32 位 hex 的 {@code device_id}；
 * 平台 bigint 设备 ID（{@code rx_device.platform_device_id}）通过 LEFT JOIN 实时带出，
 * 因此「App 事后补绑平台 ID」无需回填历史统计行，绑定后立刻全局生效。</p>
 */
@Mapper
public interface RxNotifyAlertStatMapper extends BaseMapper<RxNotifyAlertStatDO> {

    /**
     * 按 (device_id, app_package) 累加增量。
     *
     * <p>{@code acked_count} 不参与更新，保证「已消除的数不会被新消息冲掉」；
     * {@code unread_count} 与 {@code total_count} 同步加 delta，恒等式始终成立。
     */
    // SQL 在 mapper/ingest/RxNotifyAlertStatMapper.xml（MySQL 与 SQLite 各一份，见 databaseId）
    int upsertDelta(@Param("deviceId") String deviceId,
                    @Param("appPackage") String appPackage,
                    @Param("appName") String appName,
                    @Param("appCategory") String appCategory,
                    @Param("deviceIp") String deviceIp,
                    @Param("delta") int delta,
                    @Param("lastEventAt") LocalDateTime lastEventAt,
                    @Param("lastSummary") String lastSummary);

    /**
     * 查单行（upsert 之后取回 revision / unread_count 用于推送）
     */
    @Select("SELECT * FROM rx_notify_alert_stat WHERE device_id = #{deviceId} AND app_package = #{appPackage}")
    RxNotifyAlertStatDO selectByDeviceApp(@Param("deviceId") String deviceId,
                                          @Param("appPackage") String appPackage);

    /**
     * 汇总查询：可按 平台设备ID / 包名 / 最小未读数 过滤。
     *
     * <p>device_ip 优先取统计行快照，缺失时回落到 rx_device.last_ingest_ip；
     * 同时带出 device_name 与 platform_device_id（前端只认平台 bigint 设备 ID）。</p>
     */
    @Select("<script>" +
            "SELECT s.id, s.device_id, s.app_package, s.app_name, s.app_category, " +
            "       COALESCE(s.device_ip, d.last_ingest_ip) AS device_ip, " +
            "       s.total_count, s.acked_count, s.unread_count, s.revision, " +
            "       s.last_event_at, s.last_read_at, s.last_summary, " +
            "       d.device_name, d.platform_device_id " +
            "FROM rx_notify_alert_stat s " +
            "LEFT JOIN rx_device d ON d.device_id = s.device_id " +
            "WHERE 1 = 1 " +
            "<if test='platformDeviceIds != null and platformDeviceIds.size() > 0'>" +
            "  AND d.platform_device_id IN " +
            "  <foreach collection='platformDeviceIds' item='it' open='(' separator=',' close=')'>#{it}</foreach>" +
            "</if>" +
            "<if test='appPackages != null and appPackages.size() > 0'>" +
            "  AND s.app_package IN " +
            "  <foreach collection='appPackages' item='it' open='(' separator=',' close=')'>#{it}</foreach>" +
            "</if>" +
            "<if test='minUnread != null'> AND s.unread_count &gt;= #{minUnread}</if>" +
            " ORDER BY d.platform_device_id, s.device_id, s.unread_count DESC" +
            "</script>")
    List<RxNotifyAlertStatDO> selectSummary(@Param("platformDeviceIds") List<Long> platformDeviceIds,
                                            @Param("appPackages") List<String> appPackages,
                                            @Param("minUnread") Integer minUnread);

    /**
     * 查某设备下所有有未读的应用（消除前快照，用于回传 affected 与广播）。
     *
     * <p>设备定位二选一：{@code platformDeviceId}（平台 bigint，前端使用）或
     * {@code ingestDeviceId}（采集端 32 位 hex，未绑定设备的兜底）。两者都给时取并集。</p>
     */
    @Select("<script>" +
            "SELECT s.*, d.platform_device_id AS platform_device_id, d.device_name AS device_name " +
            "FROM rx_notify_alert_stat s " +
            "LEFT JOIN rx_device d ON d.device_id = s.device_id " +
            "WHERE s.unread_count &gt; 0 " +
            "<if test='appPackage != null'> AND s.app_package = #{appPackage}</if>" +
            "  AND ((#{ingestDeviceId} IS NOT NULL AND s.device_id = #{ingestDeviceId}) " +
            "       OR (#{platformDeviceId} IS NOT NULL AND s.device_id IN " +
            "           (SELECT device_id FROM rx_device WHERE platform_device_id = #{platformDeviceId})))" +
            "</script>")
    List<RxNotifyAlertStatDO> selectUnread(@Param("platformDeviceId") Long platformDeviceId,
                                           @Param("ingestDeviceId") String ingestDeviceId,
                                           @Param("appPackage") String appPackage);

    /**
     * 查项目内（平台设备 ID 集合）所有有未读的应用（scope=ALL 消除前快照）
     */
    @Select("<script>" +
            "SELECT s.*, d.platform_device_id AS platform_device_id, d.device_name AS device_name " +
            "FROM rx_notify_alert_stat s " +
            "LEFT JOIN rx_device d ON d.device_id = s.device_id " +
            "WHERE s.unread_count &gt; 0 AND d.platform_device_id IN " +
            "<foreach collection='platformDeviceIds' item='it' open='(' separator=',' close=')'>#{it}</foreach>" +
            "</script>")
    List<RxNotifyAlertStatDO> selectUnreadByPlatformDeviceIds(@Param("platformDeviceIds") List<Long> platformDeviceIds);

    /**
     * 消除未读：按 平台设备ID / 采集端设备ID（二选一或并集）定位，{@code appPackage} 为 null 表示该设备全部应用。
     */
    @Update("<script>" +
            "UPDATE rx_notify_alert_stat " +
            "SET acked_count = total_count, unread_count = 0, revision = revision + 1, last_read_at = #{now} " +
            "WHERE unread_count &gt; 0 " +
            "<if test='appPackage != null'> AND app_package = #{appPackage}</if>" +
            "  AND ((#{ingestDeviceId} IS NOT NULL AND device_id = #{ingestDeviceId}) " +
            "       OR (#{platformDeviceId} IS NOT NULL AND device_id IN " +
            "           (SELECT device_id FROM rx_device WHERE platform_device_id = #{platformDeviceId})))" +
            "</script>")
    int ackByDevice(@Param("platformDeviceId") Long platformDeviceId,
                    @Param("ingestDeviceId") String ingestDeviceId,
                    @Param("appPackage") String appPackage,
                    @Param("now") LocalDateTime now);

    /**
     * 按平台设备 ID 集合批量消除（scope=ALL，ID 由项目设备池换算而来）
     */
    @Update("<script>" +
            "UPDATE rx_notify_alert_stat " +
            "SET acked_count = total_count, unread_count = 0, revision = revision + 1, last_read_at = #{now} " +
            "WHERE unread_count &gt; 0 AND device_id IN " +
            "(SELECT device_id FROM rx_device WHERE platform_device_id IN " +
            "<foreach collection='platformDeviceIds' item='it' open='(' separator=',' close=')'>#{it}</foreach>)" +
            "</script>")
    int ackByPlatformDeviceIds(@Param("platformDeviceIds") List<Long> platformDeviceIds,
                               @Param("now") LocalDateTime now);

    /**
     * 逐条已读后扣减未读计数：{@code acked_count} 与 {@code unread_count} 同步变化，恒等式不破。
     *
     * @param delta 本次标记已读的消息条数
     */
    @Update("UPDATE rx_notify_alert_stat " +
            "SET unread_count = GREATEST(unread_count - #{delta}, 0), " +
            "    acked_count  = acked_count + #{delta}, " +
            "    revision     = revision + 1, " +
            "    last_read_at = #{now} " +
            "WHERE device_id = #{deviceId} AND app_package = #{appPackage}")
    int decrementUnread(@Param("deviceId") String deviceId,
                        @Param("appPackage") String appPackage,
                        @Param("delta") int delta,
                        @Param("now") LocalDateTime now);

    /** 单行查询（带平台设备 ID），用于逐条已读后的 acked 广播 */
    @Select("SELECT s.*, d.platform_device_id AS platform_device_id, d.device_name AS device_name " +
            "FROM rx_notify_alert_stat s LEFT JOIN rx_device d ON d.device_id = s.device_id " +
            "WHERE s.device_id = #{deviceId} AND s.app_package = #{appPackage}")
    RxNotifyAlertStatDO selectByDeviceAppWithDevice(@Param("deviceId") String deviceId,
                                                    @Param("appPackage") String appPackage);

    /**
     * 订阅范围一键已读前的未读快照：{@code ingestDeviceIds} 为空表示不限设备。
     */
    @Select("<script>" +
            "SELECT s.*, d.platform_device_id AS platform_device_id, d.device_name AS device_name " +
            "FROM rx_notify_alert_stat s LEFT JOIN rx_device d ON d.device_id = s.device_id " +
            "WHERE s.unread_count &gt; 0 " +
            "<if test='appPackage != null'> AND s.app_package = #{appPackage}</if>" +
            "<if test='ingestDeviceIds != null and ingestDeviceIds.size() > 0'> AND s.device_id IN " +
            "<foreach collection='ingestDeviceIds' item='it' open='(' separator=',' close=')'>#{it}</foreach></if>" +
            "</script>")
    List<RxNotifyAlertStatDO> selectUnreadByDeviceIds(@Param("ingestDeviceIds") List<String> ingestDeviceIds,
                                                      @Param("appPackage") String appPackage);

    /**
     * 订阅范围一键已读：整行清零（与 {@link #ackByDevice} 同语义，但按采集端设备 ID 集合定位）。
     */
    @Update("<script>" +
            "UPDATE rx_notify_alert_stat " +
            "SET acked_count = total_count, unread_count = 0, revision = revision + 1, last_read_at = #{now} " +
            "WHERE unread_count &gt; 0 " +
            "<if test='appPackage != null'> AND app_package = #{appPackage}</if>" +
            "<if test='ingestDeviceIds != null and ingestDeviceIds.size() > 0'> AND device_id IN " +
            "<foreach collection='ingestDeviceIds' item='it' open='(' separator=',' close=')'>#{it}</foreach></if>" +
            "</script>")
    int ackByDeviceIds(@Param("ingestDeviceIds") List<String> ingestDeviceIds,
                       @Param("appPackage") String appPackage,
                       @Param("now") LocalDateTime now);
}
