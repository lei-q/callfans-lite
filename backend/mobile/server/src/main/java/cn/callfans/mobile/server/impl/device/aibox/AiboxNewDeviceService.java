package cn.callfans.mobile.server.impl.device.aibox;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.server.impl.forest.BoxSnapshotProvider;
import cn.callfans.mobile.server.impl.forest.client.DeviceClient;
import cn.callfans.mobile.server.impl.forest.client.EnvProperty;
import cn.callfans.mobile.server.impl.forest.client.vo.DeviceVo;
import cn.callfans.mobile.server.impl.forest.cmdexec.ExecResult;
import cn.callfans.mobile.server.impl.forest.cmdexec.local.ExecLocal;
import cn.hutool.core.util.StrUtil;
import com.gy.android.cmd.Cmd;
import com.gy.android.cmd.LocationShutDownCmd;
import com.gy.android.cmd.ResolutionRatioCmd;
import com.gy.android.cmd.dg.AiBoxDGDeviceMockCmd;
import com.gy.android.cmd.dg.AiBoxDGDeviceProxyCmd;
import com.gy.android.cmd.dg.AiBoxDGOneClickCmd;
import com.gy.android.cmd.dg.AiBoxDGOneClickLiveCmd;
import com.gy.android.cmd.dg.AiBoxDGOneClickManufacturerCmd;
import com.gy.android.cmd.dg.AiBoxDGOneClickZoneCmd;
import jakarta.annotation.Resource;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * AIBOX（百度盒子）一键新机执行组件。
 *
 * <p>把单台与批量两条链路里重复的「容器预检 + 一串 adb 改机指令 + 硬件信息解析」收敛到这里，
 * 解决两个问题：</p>
 * <ol>
 *   <li>原来 10+ 条 adb 指令串行执行且无超时，设备离线时整条链路会长时间挂住；</li>
 *   <li>失败时只返回一句笼统的失败，前端无法判断是「设备离线」「容器没起来」还是「某条指令超时」。</li>
 * </ol>
 *
 * <p>本类只负责「执行 + 采集结果」，设备身份（指纹）赋值、落库、重启指令仍由调用方完成，
 * 因此不影响既有成功路径的写入行为。</p>
 *
 * @author everyBody
 * @since 2026-11-16
 */
@Slf4j
@Service
public class AiboxNewDeviceService {

    /** 阶段：盒子实况预检 */
    public static final String STAGE_PRECHECK = "PRECHECK";
    /** 阶段：adb 连接设备 */
    public static final String STAGE_ADB_CONNECT = "ADB_CONNECT";
    /** 阶段：关闭代理 */
    public static final String STAGE_DG_PROXY = "DG_PROXY";
    /** 阶段：清理 mock 配置 */
    public static final String STAGE_DG_MOCK = "DG_MOCK";
    /** 阶段：修改时区 */
    public static final String STAGE_DG_ZONE = "DG_ZONE";
    /** 阶段：关闭定位 */
    public static final String STAGE_LOCATION_OFF = "LOCATION_OFF";
    /** 阶段：一键新机主指令 */
    public static final String STAGE_DG_NEW_DEVICE = "DG_NEW_DEVICE";
    /** 阶段：修改厂商 */
    public static final String STAGE_DG_MANUFACTURER = "DG_MANUFACTURER";
    /** 阶段：修改串号相关属性 */
    public static final String STAGE_DG_LIVE = "DG_LIVE";
    /** 阶段：修改分辨率 */
    public static final String STAGE_RESOLUTION = "RESOLUTION";
    /** 阶段：回读校验分辨率 */
    public static final String STAGE_RESOLUTION_CHECK = "RESOLUTION_CHECK";
    /** 阶段：解析改机结果 */
    public static final String STAGE_PARSE_RESULT = "PARSE_RESULT";
    /** 阶段：查询系统版本 */
    public static final String STAGE_VERSION = "VERSION_QUERY";
    /** 阶段：确保剪切板权限（dg 写入，立即生效并持久化，无需额外重启） */
    public static final String STAGE_CLIPBOARD = "CLIPBOARD";
    /** 阶段：全部完成 */
    public static final String STAGE_COMPLETED = "COMPLETED";

    /** 一键新机目标分辨率：宽 */
    private static final String TARGET_RESOLUTION_WIDTH = "1440";
    /** 一键新机目标分辨率：高 */
    private static final String TARGET_RESOLUTION_HEIGHT = "2560";
    /** 一键新机目标分辨率：宽x高 */
    public static final String TARGET_RESOLUTION = TARGET_RESOLUTION_WIDTH + "x" + TARGET_RESOLUTION_HEIGHT;

    /**
     * 检查剪切板权限：读取容器内 {@code ro.adb.ar} 的实时值（0 表示已开启）。
     * <p>镜像里该属性实际来自只读的 {@code /system/build.prop}，且先于 /vendor 加载，
     * 旧实现改写 {@code /vendor/build.prop} 既没有写权限（remount 返回 operation not permitted），
     * 也无法覆盖已生效的 /system 值，因此改为直接读属性服务里的实时值。</p>
     */
    private static final String CLIPBOARD_CHECK_CMD = " -s {ip:port} shell getprop ro.adb.ar";

    /**
     * 写入剪切板权限：通过盒子自带的 {@code dg} 改机工具设置 {@code prop.ro.adb.ar=0}。
     * <p>{@code dg} 的 prop 模块会立即（resetprop）生效并持久化到 /data（重启后仍然生效），
     * 绕开 dm-verity 保护下不可写的 /system、/vendor 分区。</p>
     */
    private static final String CLIPBOARD_WRITE_CMD = " -s {ip:port} shell dg config -a prop.ro.adb.ar=0";

    /**
     * 单条 adb 指令超时（毫秒）。默认 15s：正常改机指令在 1~3s 内返回，
     * 15s 足以覆盖盒子忙碌抖动，同时把单台最坏耗时压在可控范围内。
     */
    @Value("${mobile.aibox.new-device.adb-command-timeout-ms:15000}")
    private long adbCommandTimeoutMs;

    /** adb connect 超时（毫秒）。设备离线时 connect 会一直重试，默认 8s 主动放弃。 */
    @Value("${mobile.aibox.new-device.adb-connect-timeout-ms:8000}")
    private long adbConnectTimeoutMs;

    /** 单台设备整条改机链路的耗时预算（毫秒），超出即中断并返回明确原因。 */
    @Value("${mobile.aibox.new-device.device-budget-ms:120000}")
    private long deviceBudgetMs;

    /** 是否启用盒子实况预检。关闭后所有设备都直接走完整 adb 链路。 */
    @Value("${mobile.aibox.new-device.precheck-enabled:true}")
    private boolean precheckEnabled;

    /**
     * 是否在一键新机链路内确保剪切板权限。
     * <p>重置（DATA_AND_IMAGE）会按镜像重建容器，{@code ro.adb.ar} 会恢复成镜像里的 1；
     * 该开关打开后，链尾通过 {@code dg config} 重新写入 0 并持久化到 /data，立即生效且重启后保持。</p>
     */
    @Value("${mobile.aibox.new-device.clipboard-ensure-enabled:true}")
    private boolean clipboardEnsureEnabled;

    /**
     * 盒子实况中「运行中」的状态关键字（逗号分隔，命中任意一个即视为运行中）。
     * <p>当前取值来自线上 info 返回的 docker 状态文案（如 {@code Up 2 hours}、{@code RUNNING}），
     * <b>需在线上用真实盒子实况再确认一次</b>，若有新增文案只需改配置，不用改代码。</p>
     */
    @Value("${mobile.aibox.new-device.running-status-keywords:Up,RUNNING}")
    private String runningStatusKeywords;

    @Resource
    private BoxSnapshotProvider boxSnapshotProvider;

    /**
     * 本地命令执行器：带超时、并行读取 stdout/stderr，超时强制销毁进程
     */
    private static final ExecLocal EXEC_LOCAL = new ExecLocal();

    /**
     * 按 nodeIp 分组批量拉取盒子实况。
     * <p>同一台盒子只调用一次 info；盒子实况不可用（接口异常）时不放进结果，
     * 由 {@link #precheck} 判定为「跳过预检」，不阻断主流程。</p>
     *
     * @param devices 待处理设备
     * @return nodeIp -> 该盒子全部容器实况
     */
    public Map<String, List<DeviceVo>> loadBoxSnapshots(Collection<MobileDevice> devices) {
        if (!precheckEnabled || devices == null || devices.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, List<DeviceVo>> snapshots = new HashMap<>();
        for (MobileDevice device : devices) {
            if (device == null || StrUtil.isBlank(device.getNodeIp())) {
                continue;
            }
            String nodeIp = device.getNodeIp();
            if (snapshots.containsKey(nodeIp)) {
                continue;
            }
            long start = System.currentTimeMillis();
            // getOrNull 内部已兜住异常：拉取失败返回 null，这里降级为「该盒子不做预检」
            List<DeviceVo> boxDevices = boxSnapshotProvider.getOrNull(nodeIp);
            if (boxDevices == null) {
                log.warn("[AIBOX新机] 盒子实况不可用，跳过预检, nodeIp={}, cost={}ms", nodeIp,
                        System.currentTimeMillis() - start);
                continue;
            }
            snapshots.put(nodeIp, boxDevices);
            log.info("[AIBOX新机] 盒子实况拉取完成, nodeIp={}, 容器数={}, cost={}ms", nodeIp,
                    boxDevices.size(), System.currentTimeMillis() - start);
        }
        return snapshots;
    }

    /**
     * 设备状态预检：容器不在运行态时直接给出可读原因，避免白跑一整条 adb 链路。
     *
     * <p>预检数据缺失（未启用 / 盒子接口异常 / 未匹配到容器）时按「未知」处理，
     * 返回 {@link AiboxPrecheckResult#isKnown()} 为 false，调用方应继续走主流程。</p>
     *
     * @param device    设备
     * @param snapshots {@link #loadBoxSnapshots} 的结果
     * @return 预检结果
     */
    public AiboxPrecheckResult precheck(MobileDevice device, Map<String, List<DeviceVo>> snapshots) {
        if (!precheckEnabled) {
            return AiboxPrecheckResult.degraded("预检未启用");
        }
        if (device == null || StrUtil.isBlank(device.getNodeIp())) {
            return AiboxPrecheckResult.degraded("设备未绑定节点，跳过预检");
        }
        if (snapshots == null || !snapshots.containsKey(device.getNodeIp())) {
            return AiboxPrecheckResult.degraded("盒子实况不可用，跳过预检");
        }
        List<DeviceVo> boxDevices = snapshots.get(device.getNodeIp());
        DeviceVo target = matchContainer(device, boxDevices);
        if (target == null) {
            return AiboxPrecheckResult.notRunning("盒子[" + device.getNodeIp()
                    + "]实况中未找到该设备容器（conIdx=" + device.getConIdx()
                    + ", deviceIp=" + device.getDeviceIp() + "），跳过改机");
        }
        if (!isRunning(target)) {
            return AiboxPrecheckResult.notRunning("设备容器未运行，盒子状态为[" + Objects.toString(target.getStatus(), "未知")
                    + "]，请先开机再执行一键新机");
        }
        return AiboxPrecheckResult.running(target);
    }

    /**
     * 执行 AIBOX 改机链路（adb 连接 + 代理/mock/时区/定位 + 一键新机 + 厂商/串号/分辨率 + 系统版本 + 剪切板权限）。
     *
     * <p>只有「adb 连接失败」「一键新机主指令失败」「总耗时超预算」会中断链路；
     * 代理、mock、时区、定位、分辨率（设置+回读校验）、系统版本、剪切板权限属于辅助动作，失败仅告警不阻断，
     * 与改造前的成功路径保持一致。</p>
     *
     * @param device       设备（需要 deviceIp 连接 adb）
     * @param brand        目标品牌
     * @param category     目标型号，为空时按品牌改机
     * @param areaCodeZone 目标时区，为空则跳过
     * @return 执行结果（含失败阶段、失败原因、各阶段耗时、prop 硬件信息）
     */
    public AiboxChainResult runNewDeviceChain(MobileDevice device, String brand, String category, String areaCodeZone) {
        String deviceIp = device.getDeviceIp();
        long start = System.currentTimeMillis();
        long deadline = start + deviceBudgetMs;
        Map<String, Long> stageCosts = new LinkedHashMap<>();

        // 1. 先建立 adb 连接：设备离线时这里就能快速失败，不再让后续每条指令各等一轮
        String connectCommand = EnvProperty.compile(DeviceClient.COMMAND_DEVICE_CONNECT, deviceIp + ":5555");
        StageExec connect = execStage(STAGE_ADB_CONNECT, deadline, stageCosts, connectCommand, adbConnectTimeoutMs);
        if (!connect.isSuccess()) {
            return fail(STAGE_ADB_CONNECT, connect.getMessage(adbConnectTimeoutMs), start, stageCosts);
        }
        // adb connect 连不上时退出码仍可能是 0，只能看输出判断
        String connectOutput = StrUtil.nullToEmpty(connect.getResult()).toLowerCase();
        if (connectOutput.contains("failed to connect") || connectOutput.contains("cannot connect")
                || connectOutput.contains("unable to connect")) {
            return fail(STAGE_ADB_CONNECT,
                    "连接设备 " + deviceIp + ":5555 失败：" + abridge(connect.getResult()), start, stageCosts);
        }

        // 2. 代理、mock、时区、定位：辅助动作，失败不阻断（与改造前一致）
        execQuietly(STAGE_DG_PROXY, deadline, stageCosts, new AiBoxDGDeviceProxyCmd(deviceIp));
        execQuietly(STAGE_DG_MOCK, deadline, stageCosts, new AiBoxDGDeviceMockCmd(deviceIp));
        if (StrUtil.isNotBlank(areaCodeZone)) {
            execQuietly(STAGE_DG_ZONE, deadline, stageCosts, new AiBoxDGOneClickZoneCmd(areaCodeZone, deviceIp));
        }
        execQuietly(STAGE_LOCATION_OFF, deadline, stageCosts, new LocationShutDownCmd(deviceIp));

        // 3. 一键新机主指令：失败即终止
        StageExec main = execStage(STAGE_DG_NEW_DEVICE, deadline, stageCosts,
                new AiBoxDGOneClickCmd(StrUtil.isNotBlank(category) ? "--model" : "--brand",
                        StrUtil.isNotBlank(category) ? category : brand, deviceIp).getCmd(),
                adbCommandTimeoutMs);
        if (!main.isSuccess()) {
            return fail(STAGE_DG_NEW_DEVICE, main.getMessage(adbCommandTimeoutMs), start, stageCosts);
        }
        String result = StrUtil.nullToEmpty(main.getResult()).replace("Success", "");

        // 4. 厂商、串号、分辨率：辅助动作，失败不阻断
        execQuietly(STAGE_DG_MANUFACTURER, deadline, stageCosts, new AiBoxDGOneClickManufacturerCmd(deviceIp));
        execQuietly(STAGE_DG_LIVE, deadline, stageCosts, new AiBoxDGOneClickLiveCmd(deviceIp));
        // 分辨率设置后必须回读校验，避免命令"假成功"导致设备停在默认分辨率
        String resolutionRatio = ensureResolution(deviceIp, deadline, stageCosts);

        // 5. 解析 prop 硬件信息：解析不出来说明改机结果不可用，按失败返回（改造前会直接抛异常）
        Map<String, String> prop = new HashMap<>();
        try {
            Map<String, String> parsed = cn.hutool.json.JSONUtil.parseObj(result).get("prop", Map.class);
            if (parsed != null) {
                prop.putAll(parsed);
            }
        } catch (Exception e) {
            log.warn("[AIBOX新机] 解析改机结果失败, deviceIp={}: {}", deviceIp, e.getMessage());
        }
        if (prop.isEmpty()) {
            return fail(STAGE_PARSE_RESULT, "改机结果解析失败，未取到 prop 硬件信息：" + abridge(result),
                    start, stageCosts);
        }
        log.info("[AIBOX新机] 新机后 adb 信息, deviceIp={}, prop={}", deviceIp, prop);

        // 6. 系统版本：单独查询，失败置空不影响改机结果
        String systemVersion = querySystemVersion(deviceIp, deadline, stageCosts);

        // 7. 剪切板权限：ro.adb.ar 实际来自只读的 /system/build.prop，改 build.prop 无效，
        //    改用盒子自带的 dg 工具写入 prop 模块（立即生效并持久化到 /data）
        ClipboardResult clipboard = ensureClipboardPermission(device, deadline, stageCosts);

        long duration = System.currentTimeMillis() - start;
        log.info("[AIBOX新机] 改机链路完成, deviceIp={}, cost={}ms, stageCosts={}, clipboard={}",
                deviceIp, duration, stageCosts, clipboard.getMessage());
        return AiboxChainResult.builder()
                .success(true)
                .stage(STAGE_COMPLETED)
                .message("执行成功")
                .result(result)
                .prop(prop)
                .systemVersion(systemVersion)
                .resolutionRatio(resolutionRatio)
                .clipboardEnabled(clipboard.getEnabled())
                .clipboardMessage(clipboard.getMessage())
                .durationMs(duration)
                .stageCosts(stageCosts)
                .build();
    }

    /**
     * 判断盒子容器是否运行中（状态关键字可配置）。
     *
     * @param vo 盒子容器实况
     * @return 运行中返回 true
     */
    public boolean isRunning(DeviceVo vo) {
        if (vo == null || StrUtil.isBlank(vo.getStatus())) {
            return false;
        }
        String status = vo.getStatus().toLowerCase();
        for (String keyword : runningStatusKeywords.split(",")) {
            String trimmed = StrUtil.trimToEmpty(keyword);
            if (!trimmed.isEmpty() && status.contains(trimmed.toLowerCase())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 在盒子实况中定位设备容器：优先 phoneSN(conIdx)，其次容器 IP，最后容器编号。
     */
    private DeviceVo matchContainer(MobileDevice device, List<DeviceVo> boxDevices) {
        if (boxDevices == null || boxDevices.isEmpty()) {
            return null;
        }
        if (device.getConIdx() != null) {
            DeviceVo byConIdx = boxDevices.stream()
                    .filter(vo -> Objects.equals(vo.getConIdx(), device.getConIdx()))
                    .findFirst().orElse(null);
            if (byConIdx != null) {
                return byConIdx;
            }
        }
        if (StrUtil.isNotBlank(device.getDeviceIp())) {
            DeviceVo byIp = boxDevices.stream()
                    .filter(vo -> device.getDeviceIp().equals(vo.getDeviceIp()))
                    .findFirst().orElse(null);
            if (byIp != null) {
                return byIp;
            }
        }
        if (StrUtil.isNotBlank(device.getDeviceCode())) {
            return boxDevices.stream()
                    .filter(vo -> device.getDeviceCode().equals(vo.getContainerId()))
                    .findFirst().orElse(null);
        }
        return null;
    }

    /**
     * 查询设备系统版本，失败返回 null（不阻断主流程）。
     */
    private String querySystemVersion(String deviceIp, long deadline, Map<String, Long> stageCosts) {
        if (System.currentTimeMillis() >= deadline) {
            stageCosts.put(STAGE_VERSION, 0L);
            return null;
        }
        long begin = System.currentTimeMillis();
        try {
            return DeviceClient.getAiboxDeviceVersionConfigInfo(deviceIp, adbCommandTimeoutMs);
        } catch (Exception e) {
            log.warn("[AIBOX新机] 查询系统版本失败, deviceIp={}: {}", deviceIp, e.getMessage());
            return null;
        } finally {
            long cost = System.currentTimeMillis() - begin;
            stageCosts.put(STAGE_VERSION, cost);
            log.info("[AIBOX新机] 阶段完成, deviceIp={}, stage={}, cost={}ms", deviceIp, STAGE_VERSION, cost);
        }
    }

    /**
     * 设置并回读校验分辨率（1440x2560）。
     *
     * <p>分辨率属于辅助动作，失败不阻断改机；但不能"静默失败"：设置后立即回读 {@code wm size}，
     * 未生效则重试一次，最终结果写入日志并回传给调用方落库。</p>
     *
     * @param deviceIp   设备独立 IP
     * @param deadline   设备总预算截止时间戳
     * @param stageCosts 阶段耗时收集器
     * @return 生效返回 {@link #TARGET_RESOLUTION}，未生效返回 null
     */
    private String ensureResolution(String deviceIp, long deadline, Map<String, Long> stageCosts) {
        String setCommand = new ResolutionRatioCmd(
                deviceIp, TARGET_RESOLUTION_WIDTH, TARGET_RESOLUTION_HEIGHT).getCmd();
        String queryCommand = EnvProperty.compile(DeviceClient.COMMAND_DEVICE_WM, deviceIp + ":5555");
        for (int attempt = 1; attempt <= 2; attempt++) {
            StageExec set = execStage(STAGE_RESOLUTION, deadline, stageCosts, setCommand, adbCommandTimeoutMs);
            if (!set.isSuccess()) {
                log.warn("[AIBOX新机] 设置分辨率失败, deviceIp={}, attempt={}, message={}",
                        deviceIp, attempt, set.getMessage(adbCommandTimeoutMs));
                continue;
            }
            StageExec query = execStage(STAGE_RESOLUTION_CHECK, deadline, stageCosts, queryCommand, adbCommandTimeoutMs);
            String wmSize = StrUtil.nullToEmpty(query.getResult());
            if (query.isSuccess() && wmSize.contains(TARGET_RESOLUTION)) {
                log.info("[AIBOX新机] 分辨率已生效, deviceIp={}, attempt={}, wmSize={}",
                        deviceIp, attempt, abridge(wmSize));
                return TARGET_RESOLUTION;
            }
            log.warn("[AIBOX新机] 分辨率未生效, deviceIp={}, attempt={}, wmSize={}",
                    deviceIp, attempt, abridge(wmSize));
        }
        return null;
    }

    /**
     * 确保容器内剪切板权限（{@code ro.adb.ar=0}）。
     *
     * <p>通过 adb 调用盒子自带的 {@code dg} 改机工具写入：</p>
     * <ol>
     *   <li>先 {@code getprop ro.adb.ar} 读实时值，已是 0 则直接跳过；</li>
     *   <li>否则执行 {@code dg config -a prop.ro.adb.ar=0}，配置持久化在 /data/misc/dg，
     *       容器重启时由 prop 模块重新应用（实测重启后 getprop 为 0）；</li>
     *   <li>命令成功后回读一次 getprop：能立即读到 0 说明已生效，读不到也视为写入成功，
     *       由调用方链尾的 RESTART 兜底生效。</li>
     * </ol>
     *
     * <p>剪切板属于辅助动作：失败仅告警，不阻断改机；dg 写入失败时最多重试 2 次。</p>
     *
     * @param device     设备（需 deviceIp）
     * @param deadline   设备总预算截止时间戳
     * @param stageCosts 阶段耗时收集器
     * @return 处理结果
     */
    private ClipboardResult ensureClipboardPermission(MobileDevice device, long deadline,
                                                      Map<String, Long> stageCosts) {
        if (!clipboardEnsureEnabled) {
            return ClipboardResult.disabled("剪切板权限检查未启用");
        }
        if (device == null || StrUtil.isBlank(device.getDeviceIp())) {
            log.warn("[AIBOX新机] 缺少设备IP，跳过剪切板权限检查, deviceId={}",
                    device == null ? null : device.getId());
            return ClipboardResult.disabled("设备缺少IP，跳过剪切板权限检查");
        }
        long begin = System.currentTimeMillis();
        String deviceIp = device.getDeviceIp();
        String checkCommand = EnvProperty.compile(CLIPBOARD_CHECK_CMD, deviceIp + ":5555");
        String writeCommand = EnvProperty.compile(CLIPBOARD_WRITE_CMD, deviceIp + ":5555");
        String lastMessage = "未执行";
        try {
            StageExec check = execStage(STAGE_CLIPBOARD, deadline, stageCosts, checkCommand, adbCommandTimeoutMs);
            if (check.isSuccess() && "0".equals(lastLine(check.getResult()))) {
                log.info("[AIBOX新机] 剪切板权限已开启，无需写入, deviceId={}, deviceIp={}",
                        device.getId(), deviceIp);
                return ClipboardResult.enabled("剪切板权限已开启，无需写入");
            }
            for (int attempt = 1; attempt <= 2; attempt++) {
                if (System.currentTimeMillis() >= deadline) {
                    return ClipboardResult.disabled("超过设备总预算，跳过剪切板权限写入");
                }
                StageExec write = execStage(STAGE_CLIPBOARD, deadline, stageCosts, writeCommand, adbCommandTimeoutMs);
                if (write.isSuccess()) {
                    // dg 写入的是持久化配置，属性可能在容器重启后才刷新，因此回读只用于判断是否已即时生效
                    StageExec verify = execStage(STAGE_CLIPBOARD, deadline, stageCosts, checkCommand, adbCommandTimeoutMs);
                    boolean appliedNow = verify.isSuccess() && "0".equals(lastLine(verify.getResult()));
                    log.info("[AIBOX新机] 剪切板权限写入成功, deviceId={}, deviceIp={}, attempt={}, appliedNow={}",
                            device.getId(), deviceIp, attempt, appliedNow);
                    return ClipboardResult.enabled(appliedNow
                            ? "剪切板权限已写入并生效"
                            : "剪切板权限已写入，容器重启后生效");
                }
                lastMessage = "dg 写入剪切板权限失败：" + write.getMessage(adbCommandTimeoutMs);
                log.warn("[AIBOX新机] 剪切板权限处理未成功, deviceId={}, deviceIp={}, attempt={}, message={}",
                        device.getId(), deviceIp, attempt, lastMessage);
            }
            return ClipboardResult.disabled(lastMessage);
        } finally {
            long cost = System.currentTimeMillis() - begin;
            stageCosts.put(STAGE_CLIPBOARD, cost);
            log.info("[AIBOX新机] 阶段完成, deviceId={}, stage={}, cost={}ms", device.getId(), STAGE_CLIPBOARD, cost);
        }
    }

    /**
     * 取命令输出中最后一行非空内容。
     *
     * @param text 命令输出
     * @return 最后一行（无内容返回空串）
     */
    private String lastLine(String text) {
        String last = "";
        for (String line : StrUtil.nullToEmpty(text).split("[\\r\\n]+")) {
            if (StrUtil.isNotBlank(line)) {
                last = line.trim();
            }
        }
        return last;
    }

    /**
     * 执行辅助阶段：失败或超预算只告警，不中断链路。
     */
    private void execQuietly(String stage, long deadline, Map<String, Long> stageCosts, Cmd cmd) {
        StageExec exec = execStage(stage, deadline, stageCosts, cmd.getCmd(), adbCommandTimeoutMs);
        if (!exec.isSuccess()) {
            log.warn("[AIBOX新机] 辅助阶段未成功, stage={}, cost={}ms, message={}",
                    stage, exec.getCostMs(), exec.getMessage(adbCommandTimeoutMs));
        }
    }

    /**
     * 执行单个阶段并记录耗时。
     *
     * @param stage    阶段名
     * @param deadline 设备总预算截止时间戳
     * @param stageCosts 阶段耗时收集器
     * @param command  adb 命令（{@link Cmd#getCmd()} 生成的完整命令行）
     * @param timeoutMillis 单条命令超时（毫秒）
     * @return 阶段执行结果
     */
    private StageExec execStage(String stage, long deadline, Map<String, Long> stageCosts,
                                String command, long timeoutMillis) {
        if (System.currentTimeMillis() >= deadline) {
            stageCosts.put(stage, 0L);
            return StageExec.builder()
                    .success(false)
                    .timedOut(true)
                    .message("设备处理已超过总预算 " + deviceBudgetMs + "ms，跳过阶段[" + stage + "]")
                    .costMs(0L)
                    .build();
        }
        long begin = System.currentTimeMillis();
        ExecResult execResult;
        try {
            // adb 以退出码判定成败，stdout/stderr 合并读取，避免把 adb 的 stderr 提示误判为失败
            execResult = EXEC_LOCAL.execCommandMerged(command, timeoutMillis);
        } catch (IOException e) {
            execResult = new ExecResult(Boolean.FALSE, "本地命令执行异常: " + e.getMessage());
        } catch (Exception e) {
            log.error("[AIBOX新机] 阶段执行异常, stage={}", stage, e);
            execResult = new ExecResult(Boolean.FALSE, "阶段执行异常: " + e.getMessage());
        }
        long cost = System.currentTimeMillis() - begin;
        stageCosts.put(stage, cost);
        boolean success = Boolean.TRUE.equals(execResult.getStates());
        boolean timedOut = execResult.isTimeout();
        log.info("[AIBOX新机] 阶段完成, stage={}, success={}, cost={}ms, timedOut={}, result={}",
                stage, success, cost, timedOut, abridge(execResult.getResult()));
        return StageExec.builder()
                .success(success)
                .timedOut(timedOut)
                .result(execResult.getResult())
                .costMs(cost)
                .build();
    }

    /**
     * 日志里截断过长的命令输出，避免刷屏。
     */
    private String abridge(String text) {
        if (text == null) {
            return "";
        }
        String singleLine = text.replaceAll("[\\r\\n]+", " ");
        return singleLine.length() > 500 ? singleLine.substring(0, 500) + "..." : singleLine;
    }

    private AiboxChainResult fail(String stage, String message, long start, Map<String, Long> stageCosts) {
        long duration = System.currentTimeMillis() - start;
        log.warn("[AIBOX新机] 改机链路失败, stage={}, cost={}ms, message={}, stageCosts={}",
                stage, duration, message, stageCosts);
        return AiboxChainResult.builder()
                .success(false)
                .stage(stage)
                .message(message)
                .durationMs(duration)
                .stageCosts(stageCosts)
                .prop(new HashMap<>())
                .build();
    }

    /**
     * 阶段执行结果。
     */
    @Data
    @Builder
    public static class StageExec {
        private boolean success;
        private boolean timedOut;
        private String result;
        private String message;
        private long costMs;

        /**
         * 生成可读的失败原因。
         */
        public String getMessage(long timeoutMs) {
            if (StrUtil.isNotBlank(message)) {
                return message;
            }
            if (timedOut) {
                return "命令执行超时(超过 " + timeoutMs + "ms)，已强制终止进程";
            }
            return StrUtil.isBlank(result) ? "命令执行失败，无输出" : abridgeStatic(result);
        }

        private static String abridgeStatic(String text) {
            String singleLine = text.replaceAll("[\\r\\n]+", " ");
            return singleLine.length() > 300 ? singleLine.substring(0, 300) + "..." : singleLine;
        }
    }

    /**
     * 改机链路结果。
     */
    @Data
    @Builder
    public static class AiboxChainResult {
        /** 是否成功 */
        private boolean success;
        /** 失败阶段，成功时为 {@link #STAGE_COMPLETED} */
        private String stage;
        /** 可读的失败原因 */
        private String message;
        /** 一键新机主指令原始输出（已去掉 Success 标记） */
        private String result;
        /** 改机后的硬件信息 */
        private Map<String, String> prop;
        /** 系统版本，查询失败为 null */
        private String systemVersion;
        /** 分辨率设置结果：回读校验生效时为 1440x2560，未生效为 null */
        private String resolutionRatio;
        /** 剪切板权限状态：true 已开启（含原本已开启），false 未写入/未确认 */
        private Boolean clipboardEnabled;
        /** 剪切板权限处理说明 */
        private String clipboardMessage;
        /** 整条链路耗时（毫秒） */
        private long durationMs;
        /** 各阶段耗时（毫秒） */
        private Map<String, Long> stageCosts;

        /**
         * 各阶段耗时摘要，便于写进批量结果与日志。
         *
         * @return 形如 {@code ADB_CONNECT=120ms,DG_PROXY=800ms}
         */
        public String stageSummary() {
            if (stageCosts == null || stageCosts.isEmpty()) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            stageCosts.forEach((stage, cost) -> {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(stage).append('=').append(cost).append("ms");
            });
            return sb.toString();
        }
    }

    /**
     * 剪切板权限处理结果。
     */
    @Data
    @Builder
    public static class ClipboardResult {
        /** true：已开启（原本已开启或本次写入成功）；false：未写入/未确认 */
        private Boolean enabled;
        /** 说明信息 */
        private String message;

        static ClipboardResult enabled(String message) {
            return ClipboardResult.builder().enabled(Boolean.TRUE).message(message).build();
        }

        static ClipboardResult disabled(String message) {
            return ClipboardResult.builder().enabled(Boolean.FALSE).message(message).build();
        }
    }

    /**
     * 盒子实况预检结果。
     */
    @Data
    public static class AiboxPrecheckResult {
        /** 是否拿到了可信的预检结论（false 表示降级跳过预检） */
        private boolean known;
        /** 容器是否运行中 */
        private boolean running;
        /** 结论说明 */
        private String message;
        /** 匹配到的容器实况 */
        private DeviceVo container;
        /** 预检耗时（毫秒） */
        private long costMs;

        static AiboxPrecheckResult running(DeviceVo container) {
            AiboxPrecheckResult result = new AiboxPrecheckResult();
            result.known = true;
            result.running = true;
            result.container = container;
            result.message = "容器运行中, 状态[" + container.getStatus() + "]";
            result.costMs = 0L;
            return result;
        }

        static AiboxPrecheckResult notRunning(String message) {
            AiboxPrecheckResult result = new AiboxPrecheckResult();
            result.known = true;
            result.running = false;
            result.message = message;
            result.costMs = 0L;
            return result;
        }

        static AiboxPrecheckResult degraded(String message) {
            AiboxPrecheckResult result = new AiboxPrecheckResult();
            result.known = false;
            result.running = true;
            result.message = message;
            result.costMs = 0L;
            return result;
        }
    }
}
