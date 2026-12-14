package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.api.entities.CloudAdbTunnelLog;
import cn.callfans.mobile.server.impl.device.cloud.mapper.CloudAdbTunnelLogMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 云机 ADB 隧道建立记录服务。
 * <p>
 * 每次在平台上创建一条 ADB 会话都会在这里落一行：申请了多长的时长、平台实际下发的截止时间、
 * 通道建好之后 ADB 到底能不能用。写库失败只记日志、不影响隧道本身 ——
 * 记录是给人看的，隧道是给业务用的，不能因为记流水把业务打断。
 *
 * @author everyBody
 * @since 2026-11-03
 */
@Slf4j
@Service
public class CloudAdbTunnelLogService {

    /**
     * 平台时间所在的时区，数据库里存的是不带时区的本地时间
     */
    @Value("${callfans.cloud.time-zone:Asia/Shanghai}")
    private String timeZone;

    @Resource
    private CloudAdbTunnelLogMapper mapper;

    /**
     * 落一条「建立通道」的记录。
     *
     * @param entity 记录内容
     * @return 记录主键，写库失败返回 null
     */
    public Long record(CloudAdbTunnelLog entity) {
        if (entity == null) {
            return null;
        }
        try {
            mapper.insert(entity);
            return entity.getId();
        } catch (Exception e) {
            log.warn("写入云机[{}] ADB 隧道建立记录失败：{}", entity.getPhoneCode(), e.getMessage());
            return null;
        }
    }

    /**
     * 回填通道建好之后的可用性校验结果。
     *
     * @param id               记录主键
     * @param adbUsable        ADB 可用性校验是否通过
     * @param sessionStatus    平台会话状态
     * @param firstConnectedAt 首次 ADB 成功时间
     * @param errorMsg         失败原因
     */
    public void markResult(Long id, Boolean adbUsable, Integer sessionStatus,
                           Instant firstConnectedAt, String errorMsg) {
        if (id == null) {
            return;
        }
        try {
            CloudAdbTunnelLog update = new CloudAdbTunnelLog();
            update.setId(id);
            update.setAdbUsable(adbUsable);
            update.setSessionStatus(sessionStatus);
            update.setFirstConnectedAt(toLocalDateTime(firstConnectedAt));
            update.setErrorMsg(errorMsg);
            mapper.updateById(update);
        } catch (Exception e) {
            log.warn("回填云机 ADB 隧道建立记录[{}]的校验结果失败：{}", id, e.getMessage());
        }
    }

    /**
     * 查某台云机最近的建立记录。
     *
     * @param phoneCode 云机业务编号
     * @param limit     最多返回多少条
     * @return 记录列表，按创建时间倒序
     */
    public List<CloudAdbTunnelLog> listRecent(String phoneCode, int limit) {
        try {
            return mapper.selectList(new LambdaQueryWrapper<CloudAdbTunnelLog>()
                    .eq(CloudAdbTunnelLog::getPhoneCode, phoneCode)
                    .orderByDesc(CloudAdbTunnelLog::getId)
                    .last("limit " + Math.max(1, limit)));
        } catch (Exception e) {
            log.warn("查询云机[{}] ADB 隧道建立记录失败：{}", phoneCode, e.getMessage());
            return List.of();
        }
    }

    /**
     * 查某台云机最近一次可用的 ADB 隧道地址。
     * <p>
     * 给任务执行侧用：云机的 ADB 只能通过隧道访问，RPA 拿到的就是这里
     * {@code local_address} 的端口（宿主地址由调用方按部署环境拼）。
     *
     * @param phoneCode 云机业务编号（{@code mobile_device.device_code}）
     * @return 形如 {@code 10.128.58.14:5555} 的地址；没有记录或查询失败时返回 null
     */
    public String latestLocalAddress(String phoneCode) {
        if (phoneCode == null || phoneCode.isBlank()) {
            return null;
        }
        try {
            CloudAdbTunnelLog latest = mapper.selectOne(new LambdaQueryWrapper<CloudAdbTunnelLog>()
                    .select(CloudAdbTunnelLog::getLocalAddress)
                    .eq(CloudAdbTunnelLog::getPhoneCode, phoneCode)
                    .isNotNull(CloudAdbTunnelLog::getLocalAddress)
                    // 建立失败的记录也写了地址，但那个端口并没有在监听，交给 RPA 只会是
                    // Connection refused；adb_usable 为 null 表示还没校验完，可以先用
                    .and(w -> w.isNull(CloudAdbTunnelLog::getAdbUsable)
                            .or()
                            .eq(CloudAdbTunnelLog::getAdbUsable, Boolean.TRUE))
                    .orderByDesc(CloudAdbTunnelLog::getId)
                    .last("limit 1"));
            return latest == null ? null : latest.getLocalAddress();
        } catch (Exception e) {
            log.warn("查询云机[{}]最近的 ADB 隧道地址失败：{}", phoneCode, e.getMessage());
            return null;
        }
    }

    /**
     * 查最近若干条建立记录里，每台云机最后用过的对外地址。
     * <p>
     * 应用重启后靠这个把端口还回去：同一台云机继续用同一个端口，
     * 运维在服务器上记下来的 {@code adb connect} 地址不会因为重启而失效。
     *
     * @param limit 最多扫描多少条记录
     * @return 云机编号 → 对外地址
     */
    public Map<String, String> listLatestAddresses(int limit) {
        Map<String, String> result = new LinkedHashMap<>();
        try {
            List<CloudAdbTunnelLog> logs = mapper.selectList(new LambdaQueryWrapper<CloudAdbTunnelLog>()
                    .select(CloudAdbTunnelLog::getPhoneCode, CloudAdbTunnelLog::getLocalAddress)
                    .isNotNull(CloudAdbTunnelLog::getLocalAddress)
                    .orderByDesc(CloudAdbTunnelLog::getId)
                    .last("limit " + Math.max(1, limit)));
            for (CloudAdbTunnelLog log : logs) {
                if (log.getPhoneCode() == null || log.getLocalAddress() == null) {
                    continue;
                }
                // 记录按主键倒序，第一条就是这台云机最近一次用的地址
                result.putIfAbsent(log.getPhoneCode(), log.getLocalAddress());
            }
        } catch (Exception e) {
            log.warn("查询云机 ADB 隧道历史地址失败：{}", e.getMessage());
        }
        return result;
    }

    /**
     * 把平台返回的时间点转成数据库里存的本地时间。
     *
     * @param instant 时间点
     * @return 本地时间，为空时返回 null
     */
    public LocalDateTime toLocalDateTime(Instant instant) {
        if (instant == null) {
            return null;
        }
        ZoneId zone = timeZone == null || timeZone.isBlank() ? ZoneId.of("Asia/Shanghai") : ZoneId.of(timeZone);
        return LocalDateTime.ofInstant(instant, zone);
    }
}
