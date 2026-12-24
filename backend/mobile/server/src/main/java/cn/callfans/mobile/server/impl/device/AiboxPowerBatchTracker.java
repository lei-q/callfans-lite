package cn.callfans.mobile.server.impl.device;

import cn.callfans.mobile.api.service.device.dto.AiboxBatchView;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * AIBOX 批量开机进度登记（Redis Hash）。
 *
 * <p>批量开机改异步后，接口只返回批次号，真实进度靠前端轮询。本类负责：
 * <pre>
 * aibox:batch:{batchId}  hash  __meta -> {"total":5,"createdAt":1700000000000}
 *                              {deviceId} -> {"state":..,"reason":..,"boxMsg":..,"vmSN":..,"deviceIp":..,"updatedAt":..}
 * </pre>
 * TTL 1 小时：批次状态只用于展示，过期即消失，不做补偿。</p>
 *
 * <p>约束：任何 Redis 异常都不得影响开机主流程（全部吞掉只 warn）；
 * 轮询接口只读本类，绝不触发 start/stop。</p>
 */
@Slf4j
@Component
public class AiboxPowerBatchTracker {

    private static final String KEY_PREFIX = "aibox:batch:";
    /** 批次元信息的 hash field，与 deviceId 区分 */
    private static final String META_FIELD = "__meta";
    private static final long TTL_SECONDS = TimeUnit.HOURS.toSeconds(1);

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * 建批次：写入总台数，并把每台设备初始化为 pending。
     */
    public void create(String batchId, List<String> deviceIds) {
        if (StrUtil.isBlank(batchId) || deviceIds == null) {
            return;
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("total", deviceIds.size());
        meta.put("createdAt", System.currentTimeMillis());
        put(batchId, META_FIELD, meta);
        for (String deviceId : deviceIds) {
            update(batchId, deviceId, AiboxBatchView.STATE_PENDING, null, null, null, null);
        }
    }

    /**
     * 更新单台进度。每台状态变更都写一次，前端轮询直接读。
     */
    public void update(String batchId, String deviceId, String state, String reason,
                       String boxMsg, String vmSN, String deviceIp) {
        if (StrUtil.isBlank(batchId) || StrUtil.isBlank(deviceId)) {
            return;
        }
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("deviceId", deviceId);
        item.put("state", state);
        item.put("reason", reason);
        item.put("boxMsg", boxMsg);
        item.put("vmSN", vmSN);
        item.put("deviceIp", deviceIp);
        item.put("updatedAt", System.currentTimeMillis());
        put(batchId, deviceId, item);
    }

    /**
     * 读批次进度。
     *
     * @return 进度快照；批次不存在（过期/非法）或 Redis 异常时返回 null，由调用方降级
     */
    public AiboxBatchView read(String batchId) {
        if (StrUtil.isBlank(batchId)) {
            return null;
        }
        try {
            Map<Object, Object> raw = redisTemplate.opsForHash().entries(KEY_PREFIX + batchId);
            if (raw == null || raw.isEmpty()) {
                return null;
            }
            JSONObject meta = parse(raw.get(META_FIELD));
            int total = meta == null
                    ? Math.max(0, raw.size() - 1) : toInt(meta.get("total"), Math.max(0, raw.size() - 1));
            List<AiboxBatchView.Device> devices = new ArrayList<>(Math.max(0, raw.size() - 1));
            for (Map.Entry<Object, Object> entry : raw.entrySet()) {
                if (META_FIELD.equals(String.valueOf(entry.getKey()))) {
                    continue;
                }
                JSONObject item = parse(entry.getValue());
                if (item == null) {
                    continue;
                }
                AiboxBatchView.Device device = new AiboxBatchView.Device();
                device.setDeviceId(str(item.get("deviceId")));
                device.setState(StrUtil.blankToDefault(str(item.get("state")), AiboxBatchView.STATE_UNKNOWN));
                device.setReason(str(item.get("reason")));
                device.setBoxMsg(str(item.get("boxMsg")));
                device.setVmSN(str(item.get("vmSN")));
                device.setDeviceIp(str(item.get("deviceIp")));
                device.setUpdatedAt(toLong(item.get("updatedAt")));
                devices.add(device);
            }
            return AiboxBatchView.of(batchId, total, devices);
        } catch (Exception e) {
            log.warn("读批次进度失败, batchId={}", batchId, e);
            return null;
        }
    }

    private void put(String batchId, String field, Map<String, Object> value) {
        if (StrUtil.isBlank(batchId) || StrUtil.isBlank(field)) {
            return;
        }
        try {
            String key = KEY_PREFIX + batchId;
            redisTemplate.opsForHash().put(key, field, JSONUtil.toJsonStr(value));
            redisTemplate.expire(key, TTL_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("写批次进度失败(不影响开机), batchId={}, field={}", batchId, field, e);
        }
    }

    /**
     * 解析 hash 值。Redis 用 JSON 序列化时字符串会被再包一层引号，这里先剥掉。
     */
    private static JSONObject parse(Object raw) {
        if (raw == null) {
            return null;
        }
        String text = String.valueOf(raw).trim();
        if (text.length() >= 2 && text.charAt(0) == '"' && text.charAt(text.length() - 1) == '"') {
            text = text.substring(1, text.length() - 1).replace("\\\"", "\"");
        }
        if (!text.startsWith("{")) {
            return null;
        }
        try {
            return JSONUtil.parseObj(text);
        } catch (Exception e) {
            return null;
        }
    }

    private static String str(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value);
        return "null".equals(text) ? null : text;
    }

    private static int toInt(Object value, int fallback) {
        Long parsed = toLong(value);
        return parsed == null ? fallback : parsed.intValue();
    }

    private static Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
