package cn.callfans.ingest.server.dao.mapper;

import cn.callfans.ingest.server.dao.entity.RxDeviceDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 设备注册表 Mapper
 */
@Mapper
public interface RxDeviceMapper extends BaseMapper<RxDeviceDO> {

    /**
     * 记录最近一次心跳，并顺带刷新客户端上报的 IP / 版本信息（空值不覆盖）+ V7 新增的健康字段
     */
    @Update("UPDATE rx_device SET last_heartbeat_at = NOW(), " +
            "last_ingest_ip = COALESCE(#{ip}, last_ingest_ip), " +
            "lan_ip = COALESCE(#{lanIp}, lan_ip), " +
            "app_version = COALESCE(#{appVersion}, app_version), " +
            "profile_json = COALESCE(#{profileJson}, profile_json), " +
            "platform_device_id = COALESCE(#{platformDeviceId}, platform_device_id), " +
            "nls_connected = COALESCE(#{nlsConnected}, nls_connected), " +
            "permission_granted = COALESCE(#{permissionGranted}, permission_granted), " +
            "battery_optimization_ignored = COALESCE(#{batteryOptimizationIgnored}, battery_optimization_ignored), " +
            "queue_depth = COALESCE(#{queueDepth}, queue_depth), " +
            "oldest_pending_age_ms = COALESCE(#{oldestPendingAgeMs}, oldest_pending_age_ms), " +
            "last_upload_at = COALESCE(#{lastUploadAt}, last_upload_at) " +
            "WHERE device_id = #{deviceId}")
    int touchHeartbeat(@Param("deviceId") String deviceId,
                       @Param("ip") String ip,
                       @Param("lanIp") String lanIp,
                       @Param("appVersion") String appVersion,
                       @Param("profileJson") String profileJson,
                       @Param("platformDeviceId") Long platformDeviceId,
                       @Param("nlsConnected") Boolean nlsConnected,
                       @Param("permissionGranted") Boolean permissionGranted,
                       @Param("batteryOptimizationIgnored") Boolean batteryOptimizationIgnored,
                       @Param("queueDepth") Integer queueDepth,
                       @Param("oldestPendingAgeMs") Long oldestPendingAgeMs,
                       @Param("lastUploadAt") java.time.LocalDateTime lastUploadAt);

    /**
     * 记录最近一次上送 + 累计事件
     */
    @Update("UPDATE rx_device SET last_ingest_at = NOW(), last_ingest_ip = #{ip}, " +
            "last_ingest_ua = #{ua}, total_events_ingested = total_events_ingested + #{accepted} " +
            "WHERE device_id = #{deviceId}")
    int touchIngest(@Param("deviceId") String deviceId,
                    @Param("ip") String ip,
                    @Param("ua") String ua,
                    @Param("accepted") int accepted);

    /**
     * 平台设备 ID → 采集端设备 ID 集合（一个平台设备可能有多个重装实例）
     */
    @Select("<script>SELECT device_id FROM rx_device WHERE platform_device_id IN " +
            "<foreach collection='platformDeviceIds' item='it' open='(' separator=',' close=')'>#{it}</foreach>" +
            "</script>")
    List<String> selectDeviceIdsByPlatformDeviceIds(@Param("platformDeviceIds") List<Long> platformDeviceIds);

    /**
     * 按来源 IP 查尚未绑定平台设备的采集端设备。
     *
     * <p>老版本 App 不上报 platformDeviceId，只有注册/心跳/上送 IP，
     * 因此用「平台设备的 IP」反查「同一 IP 上的采集端设备」做自动补绑。
     * 同时匹配来源 IP 与客户端自报的局域网 IP。</p>
     */
    @Select("SELECT device_id FROM rx_device " +
            "WHERE platform_device_id IS NULL " +
            "  AND (last_ingest_ip = #{ip} OR lan_ip = #{ip})")
    List<String> selectUnboundDeviceIdsByIp(@Param("ip") String ip);

    /**
     * 补绑平台设备 ID。只填空值（{@code IS NULL}），不会覆盖已有的绑定关系。
     *
     * @return 1 = 本次绑定成功；0 = 已被别处绑定或设备不存在
     */
    @Update("UPDATE rx_device SET platform_device_id = #{platformDeviceId} " +
            "WHERE device_id = #{deviceId} AND platform_device_id IS NULL")
    int bindPlatformDeviceId(@Param("deviceId") String deviceId,
                             @Param("platformDeviceId") Long platformDeviceId);

    /**
     * 查询采集端设备当前已绑定的平台设备 ID（未绑定返回 null）
     */
    @Select("SELECT platform_device_id FROM rx_device WHERE device_id = #{deviceId}")
    Long selectPlatformDeviceId(@Param("deviceId") String deviceId);

    /**
     * 累加被拒事件数
     */
    @Update("UPDATE rx_device SET total_events_rejected = total_events_rejected + #{rejected} WHERE device_id = #{deviceId}")
    int addRejectedCount(@Param("deviceId") String deviceId, @Param("rejected") int rejected);
}
