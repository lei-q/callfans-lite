package cn.callfans.admin.lite.platform.asset;

import cn.callfans.commons.utils.SecurityUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.Collectors;

/**
 * 关联中心「正式启用」异步任务：提交时落库并立即返回任务 ID，后台线程逐设备绑定账号/代理并启用代理，
 * 前端轮询进度；失败按反向顺序回滚本次改动，终态补写一条 OFFICIAL_ENABLE 审计日志。
 */
@Service
public class PlatformAssociationEnableTaskService {
    private static final Logger log = LoggerFactory.getLogger(PlatformAssociationEnableTaskService.class);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_RUNNING = "RUNNING";
    private static final String STATUS_SUCCESS = "SUCCESS";
    private static final String STATUS_FAILED = "FAILED";
    private static final String STATUS_UNKNOWN = "UNKNOWN";

    private static final String STAGE_ACCOUNT_BIND = "accountBind";
    private static final String STAGE_PROXY_BIND = "proxyBind";
    private static final String STAGE_PROXY_ENABLE = "proxyEnable";
    private static final String STAGE_DONE = "done";

    private static final String ROLLBACK_NONE = "NONE";
    private static final String ROLLBACK_SUCCESS = "SUCCESS";
    private static final String ROLLBACK_PARTIAL = "PARTIAL";
    private static final String ROLLBACK_FAILED = "FAILED";

    private static final String STEP_PENDING = "PENDING";
    private static final String STEP_RUNNING = "RUNNING";
    private static final String STEP_SUCCESS = "SUCCESS";
    private static final String STEP_FAILED = "FAILED";
    private static final String STEP_SKIPPED = "SKIPPED";

    private static final String RB_ACCOUNT = "ACCOUNT";
    private static final String RB_PROXY_BIND = "PROXY_BIND";
    private static final String RB_PROXY_ENABLE = "PROXY_ENABLE";

    private static final int CODE_PARAM = 400;
    private static final int CODE_CONFLICT = 400410;
    private static final int CODE_NOT_FOUND = 400404;
    private static final int UNKNOWN_COOLDOWN_MINUTES = 10;
    private static final int MAX_ITEM_REASON_LENGTH = 512;
    private static final int MAX_REASON_LENGTH = 1024;

    private static final Set<String> ALL_STATUSES = Set.of(
            STATUS_PENDING, STATUS_RUNNING, STATUS_SUCCESS, STATUS_FAILED, STATUS_UNKNOWN);

    private final JdbcTemplate jdbc;
    private final ObjectMapper om;
    private final PlatformAssetService asset;
    private final PlatformAutoAssociateLogService auditLog;
    private final Executor enableExecutor;
    private final Object submitLock = new Object();

    public PlatformAssociationEnableTaskService(JdbcTemplate jdbc, ObjectMapper om, PlatformAssetService asset,
                                                PlatformAutoAssociateLogService auditLog,
                                                @Qualifier("associationEnableExecutor") Executor enableExecutor) {
        this.jdbc = jdbc;
        this.om = om;
        this.asset = asset;
        this.auditLog = auditLog;
        this.enableExecutor = enableExecutor;
    }

    // ───────────────────────── 对外接口 ─────────────────────────

    public Map<String, Object> submit(Map<String, Object> body) {
        String batchId = trimToNull(str(body == null ? null : body.get("batchId")), 64);
        if (batchId == null) throw new PlatformAssetException(CODE_PARAM, "批次号不能为空");
        synchronized (submitLock) {
            Task existing = findByBatchId(batchId);
            if (existing != null) return toSubmitMap(existing);

            NormalizedRequest request = normalize(body, batchId);
            checkConflict(request);

            LocalDateTime now = LocalDateTime.now();
            Task task = new Task();
            task.batchId = batchId;
            task.operatorName = currentUsername();
            task.locale = Locale.SIMPLIFIED_CHINESE.toLanguageTag();
            task.status = STATUS_PENDING;
            task.stage = null;
            task.totalCount = request.items.size();
            task.processedCount = 0;
            task.totalSteps = request.totalSteps;
            task.completedSteps = 0;
            task.progressPercent = 0;
            task.requestJson = json(request.normalized);
            task.itemsJson = json(request.items);
            task.proxiesJson = json(request.proxies);
            task.rollbackJson = "[]";
            task.rollbackStatus = ROLLBACK_NONE;
            task.createTime = now.format(TIME_FMT);
            task.updateTime = task.createTime;
            try {
                insertTask(task);
            } catch (DataIntegrityViolationException e) {
                Task existed = findByBatchId(batchId);
                if (existed != null) return toSubmitMap(existed);
                throw e;
            }
            Task saved = findById(task.id);
            if (saved == null) saved = task;
            try {
                final long taskId = saved.id;
                enableExecutor.execute(() -> execute(taskId));
            } catch (RejectedExecutionException e) {
                markRejected(saved);
                throw new PlatformAssetException(CODE_CONFLICT, "提交繁忙，请稍后重试");
            }
            return toSubmitMap(saved);
        }
    }

    public Map<String, Object> detail(String taskId) {
        Task task = findById(parseTaskId(taskId));
        if (task == null) throw new PlatformAssetException(CODE_NOT_FOUND, "启用任务不存在或已过期");
        return toDetailMap(task);
    }

    public List<Map<String, Object>> list(String status, Integer limit) {
        int size = limit == null || limit <= 0 ? 20 : Math.min(limit, 50);
        boolean hasStatus = status != null && !status.isBlank();
        List<String> statuses = parseStatuses(status);
        if (hasStatus && statuses.isEmpty()) return new ArrayList<>();

        StringBuilder sql = new StringBuilder("SELECT * FROM association_enable_task WHERE deleted = 0");
        List<Object> args = new ArrayList<>();
        if (!statuses.isEmpty()) {
            sql.append(" AND status IN (");
            for (int i = 0; i < statuses.size(); i++) {
                if (i > 0) sql.append(",");
                sql.append("?");
                args.add(statuses.get(i));
            }
            sql.append(")");
        }
        String operator = currentUsername();
        if (operator != null) {
            sql.append(" AND operator_name = ?");
            args.add(operator);
        }
        sql.append(" ORDER BY create_time DESC, id DESC LIMIT ?");
        args.add(size);
        List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), args.toArray());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : rows) out.add(toSummaryMap(toTask(row)));
        return out;
    }

    // ───────────────────────── 提交校验 ─────────────────────────

    private NormalizedRequest normalize(Map<String, Object> body, String batchId) {
        Object rawList = body == null ? null : body.get("deviceEnables");
        if (!(rawList instanceof List<?> devices) || devices.isEmpty()) {
            throw new PlatformAssetException(CODE_PARAM, "请选择设备");
        }
        Set<String> seenDeviceIds = new LinkedHashSet<>();
        List<Map<String, Object>> normalizedDevices = new ArrayList<>();
        List<Item> items = new ArrayList<>();
        Set<String> proxyIds = new LinkedHashSet<>();
        int totalSteps = 0;

        for (Object rawObj : devices) {
            Map<String, Object> raw = asMap(rawObj);
            String deviceId = trimToNull(str(raw.get("deviceId")), 128);
            if (deviceId == null) throw new PlatformAssetException(CODE_PARAM, "设备 ID 不能为空");
            if (!seenDeviceIds.add(deviceId)) {
                throw new PlatformAssetException(CODE_PARAM, "设备重复：" + deviceId);
            }
            String deviceIp = trimToNull(str(raw.get("deviceIp")), 128);
            List<String> accountIds = distinctStrings(raw.get("accountIds"));
            List<String> accountNames = strings(raw.get("accountNames"));
            String proxyId = trimToNull(str(raw.get("proxyId")), 128);
            String proxyText = trimToNull(str(raw.get("proxyText")), 255);

            if (accountIds.isEmpty() && proxyId == null) {
                String label = deviceIp != null ? deviceIp : deviceId;
                throw new PlatformAssetException(CODE_PARAM, "设备 " + label + " 未选择账号或代理");
            }

            Map<String, Object> normalized = new LinkedHashMap<>();
            normalized.put("deviceId", deviceId);
            normalized.put("deviceIp", deviceIp);
            normalized.put("accountIds", accountIds);
            normalized.put("accountNames", accountNames);
            normalized.put("proxyId", proxyId);
            normalized.put("proxyText", proxyText);
            normalizedDevices.add(normalized);

            Item item = new Item();
            item.deviceId = deviceId;
            item.deviceIp = deviceIp;
            item.accountIds = new ArrayList<>(accountIds);
            item.accountNames = new ArrayList<>(accountNames);
            item.proxyId = proxyId;
            item.proxyText = proxyText;
            item.accountStatus = accountIds.isEmpty() ? STEP_SKIPPED : STEP_PENDING;
            item.proxyBindStatus = proxyId == null ? STEP_SKIPPED : STEP_PENDING;
            item.status = STEP_PENDING;
            items.add(item);

            if (!accountIds.isEmpty()) totalSteps++;
            if (proxyId != null) {
                totalSteps++;
                proxyIds.add(proxyId);
            }
        }

        List<ProxyItem> proxies = new ArrayList<>();
        for (String proxyId : proxyIds) {
            ProxyItem proxy = new ProxyItem();
            proxy.proxyId = proxyId;
            proxy.status = STEP_PENDING;
            proxies.add(proxy);
        }
        totalSteps += proxies.size();

        Map<String, Object> normalizedDto = new LinkedHashMap<>();
        normalizedDto.put("batchId", batchId);
        normalizedDto.put("deviceEnables", normalizedDevices);
        return new NormalizedRequest(batchId, normalizedDto, items, proxies, totalSteps);
    }

    private void checkConflict(NormalizedRequest request) {
        Set<String> requestedDevices = request.normalizedDevices.stream()
                .map(d -> str(d.get("deviceId"))).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> requestedProxies = request.normalizedDevices.stream()
                .map(d -> str(d.get("proxyId"))).filter(Objects::nonNull).collect(Collectors.toSet());
        String cutoff = LocalDateTime.now().minusMinutes(UNKNOWN_COOLDOWN_MINUTES).format(TIME_FMT);
        List<Map<String, Object>> active = jdbc.queryForList(
                "SELECT request_json FROM association_enable_task WHERE deleted = 0 AND "
                        + "(status IN ('PENDING','RUNNING') OR (status = 'UNKNOWN' AND finish_time IS NOT NULL AND finish_time >= ?))",
                cutoff);
        for (Map<String, Object> row : active) {
            String json = str(row.get("request_json"));
            if (json == null || json.isBlank()) continue;
            try {
                JsonNode root = om.readTree(json);
                JsonNode arr = root.get("deviceEnables");
                if (arr == null || !arr.isArray()) continue;
                for (JsonNode device : arr) {
                    String deviceId = device.path("deviceId").isTextual() ? device.get("deviceId").asText() : null;
                    String proxyId = device.path("proxyId").isTextual() ? device.get("proxyId").asText() : null;
                    if (deviceId != null && requestedDevices.contains(deviceId)) throw conflict(deviceId);
                    if (proxyId != null && requestedProxies.contains(proxyId)) throw conflict(proxyId);
                }
            } catch (PlatformAssetException e) {
                throw e;
            } catch (Exception e) {
                log.warn("解析启用任务请求快照失败: {}", e.getMessage());
            }
        }
    }

    private PlatformAssetException conflict(String target) {
        return new PlatformAssetException(CODE_CONFLICT, "设备或代理正在启用中：" + target + "，请稍后重试");
    }

    private void markRejected(Task task) {
        try {
            task.status = STATUS_FAILED;
            task.failReason = "提交繁忙，请稍后重试";
            task.rollbackStatus = ROLLBACK_NONE;
            task.finishTime = LocalDateTime.now().format(TIME_FMT);
            task.costMs = 0;
            task.progressPercent = 0;
            task.updateTime = task.finishTime;
            persist(task);
        } catch (Exception e) {
            log.error("标记提交被拒绝的任务失败: taskId={}", task.id, e);
        }
    }

    // ───────────────────────── 后台执行 ─────────────────────────

    private void execute(long taskId) {
        Task task = findById(taskId);
        if (task == null || !STATUS_PENDING.equals(task.status)) return;

        List<Item> items = parseItems(task.itemsJson);
        List<ProxyItem> proxies = parseProxies(task.proxiesJson);
        RuntimeState state = new RuntimeState(task, items, proxies);

        task.status = STATUS_RUNNING;
        task.startTime = LocalDateTime.now().format(TIME_FMT);
        task.stage = null;
        clearCurrent(task);
        recalcProgress(task, true);
        task.itemsJson = json(items);
        task.proxiesJson = json(proxies);
        persist(state);

        try {
            for (int i = 0; i < items.size(); i++) {
                state.currentItemIndex = i;
                Item item = items.get(i);
                item.status = STEP_RUNNING;
                state.currentDeviceLabel = firstNonBlank(item.deviceIp, item.deviceId);

                // 账号绑定
                if (item.accountIds != null && !item.accountIds.isEmpty()) {
                    state.currentStage = STAGE_ACCOUNT_BIND;
                    item.accountStatus = STEP_RUNNING;
                    setCurrent(task, STAGE_ACCOUNT_BIND, item.deviceId, item.deviceIp, item.proxyId);
                    persist(state);

                    List<String> bound = asset.boundAccountIds(item.deviceId);
                    List<String> need = new ArrayList<>();
                    for (String accountId : item.accountIds) if (!bound.contains(accountId)) need.add(accountId);
                    if (!need.isEmpty()) {
                        asset.bindAccounts(item.deviceId, need);
                        state.rollbackItems.add(RollbackItem.account(item.deviceId, need));
                    }
                    item.accountStatus = STEP_SUCCESS;
                    task.completedSteps = nvl(task.completedSteps) + 1;
                    persist(state);
                } else {
                    item.accountStatus = STEP_SKIPPED;
                }

                // 代理绑定
                if (!isBlank(item.proxyId)) {
                    state.currentStage = STAGE_PROXY_BIND;
                    item.proxyBindStatus = STEP_RUNNING;
                    setCurrent(task, STAGE_PROXY_BIND, item.deviceId, item.deviceIp, item.proxyId);
                    persist(state);

                    Map<String, Object> cur = asset.proxyBinding(item.deviceId);
                    String boundProxyId = str(cur.get("proxyId"));
                    if (!item.proxyId.equals(boundProxyId)) {
                        asset.bindProxy(item.proxyId, item.deviceId, item.deviceIp);
                        state.rollbackItems.add(RollbackItem.proxyBind(item.proxyId, item.deviceId));
                    }
                    item.proxyBindStatus = STEP_SUCCESS;
                    task.completedSteps = nvl(task.completedSteps) + 1;
                    persist(state);
                } else {
                    item.proxyBindStatus = STEP_SKIPPED;
                }

                item.status = STEP_SUCCESS;
                task.processedCount = nvl(task.processedCount) + 1;
                persist(state);
            }

            // 所有设备绑定完成后统一启用代理
            state.currentItemIndex = -1;
            state.currentDeviceLabel = "";
            for (int i = 0; i < proxies.size(); i++) {
                state.currentProxyIndex = i;
                ProxyItem proxy = proxies.get(i);
                state.currentStage = STAGE_PROXY_ENABLE;
                proxy.status = STEP_RUNNING;
                setCurrent(task, STAGE_PROXY_ENABLE, null, null, proxy.proxyId);
                persist(state);

                state.rollbackItems.add(RollbackItem.proxyEnable(proxy.proxyId));
                asset.setProxyEnabled(proxy.proxyId, true);
                proxy.status = STEP_SUCCESS;
                task.completedSteps = nvl(task.completedSteps) + 1;
                persist(state);
            }

            task.status = STATUS_SUCCESS;
            task.stage = STAGE_DONE;
            task.processedCount = nvl(task.totalCount);
            task.progressPercent = 100;
            clearCurrent(task);
            String finish = LocalDateTime.now().format(TIME_FMT);
            task.finishTime = finish;
            task.costMs = costMs(task, finish);
            task.rollbackStatus = ROLLBACK_NONE;
            task.rollbackJson = "[]";
            task.itemsJson = json(items);
            task.proxiesJson = json(proxies);
            persist(task);
            writeLog(task, items, proxies);
        } catch (Exception e) {
            handleFailure(state, e);
        }
    }

    private void handleFailure(RuntimeState state, Exception e) {
        Task task = state.task;
        try {
            String rawReason = firstNonBlank(e.getMessage(), e.getClass().getSimpleName());
            boolean timeout = !(e instanceof PlatformAssetException) && isTimeoutException(e);
            String stepReason = timeout
                    ? "启用超时：未在规定时间内返回结果，代理可能仍在启用中，请勿重复提交，稍后到设备列表确认结果"
                    : rawReason;

            markCurrentFailed(state, stepReason);
            task.stage = state.currentStage;
            clearCurrent(task);
            String finish = LocalDateTime.now().format(TIME_FMT);
            task.finishTime = finish;
            task.costMs = costMs(task, finish);

            if (timeout) {
                task.status = STATUS_UNKNOWN;
                task.failStage = state.currentStage;
                task.failReason = stepReason;
                task.rollbackStatus = ROLLBACK_NONE;
                task.rollbackJson = "[]";
                recalcProgress(task, true);
                task.itemsJson = json(state.items);
                task.proxiesJson = json(state.proxies);
                persist(state);
                writeLog(task, state.items, state.proxies);
                log.error("正式启用任务超时，结果未知，不回滚: taskId={}, stage={}, error={}",
                        task.id, state.currentStage, e.getMessage(), e);
                return;
            }

            List<RollbackFailure> failures = rollback(state.rollbackItems);
            task.rollbackStatus = resolveRollbackStatus(state.rollbackItems.size(), failures.size());
            task.rollbackJson = json(failures);
            task.failReason = buildEnableFailureMessage(
                    state.currentDeviceLabel, state.currentStage, rawReason,
                    !state.rollbackItems.isEmpty(), !failures.isEmpty());
            task.status = STATUS_FAILED;
            task.failStage = state.currentStage;
            recalcProgress(task, true);
            task.itemsJson = json(state.items);
            task.proxiesJson = json(state.proxies);
            persist(state);
            writeLog(task, state.items, state.proxies);
            log.error("正式启用任务失败，已执行回滚: taskId={}, stage={}, rollbackStatus={}, error={}",
                    task.id, state.currentStage, task.rollbackStatus, e.getMessage(), e);
        } catch (Exception ex) {
            log.error("处理正式启用任务失败结果时异常: taskId={}", task.id, ex);
            fallbackToUnknown(state);
        }
    }

    private List<RollbackFailure> rollback(List<RollbackItem> items) {
        List<RollbackFailure> failures = new ArrayList<>();
        for (int i = items.size() - 1; i >= 0; i--) {
            RollbackItem item = items.get(i);
            try {
                switch (item.type) {
                    case RB_ACCOUNT -> asset.unbindAccounts(item.deviceId, item.accountIds);
                    case RB_PROXY_BIND -> {
                        Map<String, Object> cur = asset.proxyBinding(item.deviceId);
                        String assId = str(cur.get("assId"));
                        if (isBlank(assId)) {
                            failures.add(failure(RB_PROXY_BIND, item.target(), "未找到绑定关系"));
                        } else {
                            asset.unbindProxy(item.proxyId, assId);
                        }
                    }
                    case RB_PROXY_ENABLE -> asset.setProxyEnabled(item.proxyId, false);
                    default -> log.warn("未知回滚类型: {}", item.type);
                }
            } catch (Exception e) {
                failures.add(failure(item.type, item.target(), firstNonBlank(e.getMessage(), e.getClass().getSimpleName())));
                log.error("回滚失败: type={}, target={}", item.type, item.target(), e);
            }
        }
        return failures;
    }

    private RollbackFailure failure(String type, String target, String reason) {
        RollbackFailure failure = new RollbackFailure();
        failure.type = type;
        failure.target = target;
        failure.reason = trim(reason, MAX_ITEM_REASON_LENGTH);
        return failure;
    }

    private String resolveRollbackStatus(int rollbackItemCount, int failureCount) {
        if (rollbackItemCount <= 0) return ROLLBACK_NONE;
        if (failureCount <= 0) return ROLLBACK_SUCCESS;
        return failureCount >= rollbackItemCount ? ROLLBACK_FAILED : ROLLBACK_PARTIAL;
    }

    private String buildEnableFailureMessage(String deviceLabel, String stage, String reason,
                                             boolean rollbackExecuted, boolean rollbackIncomplete) {
        String stageLabel = switch (stage == null ? "" : stage) {
            case STAGE_ACCOUNT_BIND -> "账号绑定";
            case STAGE_PROXY_BIND -> "代理绑定";
            case STAGE_PROXY_ENABLE -> "代理启用";
            default -> "";
        };
        String scope = "";
        if (!stageLabel.isEmpty()) {
            scope = !isBlank(deviceLabel) ? stageLabel + "（" + deviceLabel + "）" : stageLabel;
        } else if (!isBlank(deviceLabel)) {
            scope = deviceLabel;
        }
        String head;
        if (!rollbackExecuted) {
            head = "启用失败";
        } else if (rollbackIncomplete) {
            head = "启用失败，回滚未全部成功";
        } else {
            head = "启用失败，已回滚操作";
        }
        if (isBlank(scope)) return head + "：" + reason;
        return head + "：" + scope + "失败，" + reason;
    }

    private void markCurrentFailed(RuntimeState state, String reason) {
        String itemReason = trim(reason, MAX_ITEM_REASON_LENGTH);
        if (state.currentItemIndex >= 0 && state.currentItemIndex < state.items.size()) {
            Item item = state.items.get(state.currentItemIndex);
            item.status = STEP_FAILED;
            item.failReason = itemReason;
            if (STAGE_ACCOUNT_BIND.equals(state.currentStage)) item.accountStatus = STEP_FAILED;
            else if (STAGE_PROXY_BIND.equals(state.currentStage)) item.proxyBindStatus = STEP_FAILED;
        }
        if (state.currentProxyIndex >= 0 && state.currentProxyIndex < state.proxies.size()) {
            ProxyItem proxy = state.proxies.get(state.currentProxyIndex);
            proxy.status = STEP_FAILED;
            proxy.failReason = itemReason;
        }
    }

    private void fallbackToUnknown(RuntimeState state) {
        Task task = state.task;
        try {
            task.status = STATUS_UNKNOWN;
            task.failStage = state.currentStage;
            task.failReason = trim("服务重启，任务执行中断，结果未知，请到设备列表确认", MAX_REASON_LENGTH);
            task.rollbackStatus = ROLLBACK_NONE;
            task.rollbackJson = "[]";
            clearCurrent(task);
            String finish = LocalDateTime.now().format(TIME_FMT);
            task.finishTime = finish;
            task.costMs = costMs(task, finish);
            task.itemsJson = json(state.items);
            task.proxiesJson = json(state.proxies);
            recalcProgress(task, true);
            persist(state);
        } catch (Exception ignore) {
            log.error("兜底更新正式启用任务状态失败: taskId={}", task.id, ignore);
        }
    }

    /** 服务重启后仍处于 PENDING/RUNNING 的任务无法确认下游状态，统一标记为 UNKNOWN。 */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterruptedTasks() {
        List<Map<String, Object>> rows;
        try {
            rows = jdbc.queryForList(
                    "SELECT * FROM association_enable_task WHERE deleted = 0 AND status IN ('PENDING','RUNNING')");
        } catch (Exception e) {
            log.debug("读取中断的正式启用任务失败（可能表尚未初始化）: {}", e.getMessage());
            return;
        }
        for (Map<String, Object> row : rows) {
            Task task = toTask(row);
            try {
                String reason = "服务重启，任务执行中断，结果未知，请到设备列表确认";
                List<Item> items = parseItems(task.itemsJson);
                List<ProxyItem> proxies = parseProxies(task.proxiesJson);
                markInterrupted(items, proxies, reason);
                task.status = STATUS_UNKNOWN;
                task.failStage = task.stage;
                task.failReason = reason;
                task.rollbackStatus = ROLLBACK_NONE;
                task.rollbackJson = "[]";
                clearCurrent(task);
                String finish = LocalDateTime.now().format(TIME_FMT);
                task.finishTime = finish;
                task.costMs = costMs(task, finish);
                task.itemsJson = json(items);
                task.proxiesJson = json(proxies);
                recalcProgress(task, true);
                persist(task);
                writeLog(task, items, proxies);
                log.warn("服务重启恢复：正式启用任务标记为 UNKNOWN, taskId={}", task.id);
            } catch (Exception e) {
                log.error("恢复中断的正式启用任务失败: taskId={}", task.id, e);
            }
        }
    }

    // ───────────────────────── 持久化 ─────────────────────────

    private void insertTask(Task t) {
        jdbc.update("INSERT INTO association_enable_task("
                        + "batch_id, operator_name, locale, status, stage, total_count, processed_count, total_steps, "
                        + "completed_steps, progress_percent, current_device_id, current_device_ip, current_proxy_id, "
                        + "request_json, items_json, proxies_json, rollback_json, fail_stage, fail_reason, rollback_status, "
                        + "cost_ms, start_time, finish_time, create_time, update_time, deleted) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,0)",
                t.batchId, t.operatorName, t.locale, t.status, t.stage, t.totalCount, t.processedCount, t.totalSteps,
                t.completedSteps, t.progressPercent, t.currentDeviceId, t.currentDeviceIp, t.currentProxyId,
                t.requestJson, t.itemsJson, t.proxiesJson, t.rollbackJson, t.failStage, t.failReason, t.rollbackStatus,
                t.costMs, t.startTime, t.finishTime, t.createTime, t.updateTime);
        Long id = jdbc.queryForObject("SELECT id FROM association_enable_task WHERE batch_id = ?", Long.class, t.batchId);
        t.id = id == null ? 0L : id;
    }

    private void persist(Task t) {
        t.updateTime = LocalDateTime.now().format(TIME_FMT);
        jdbc.update("UPDATE association_enable_task SET status=?, stage=?, total_count=?, processed_count=?, "
                        + "total_steps=?, completed_steps=?, progress_percent=?, current_device_id=?, current_device_ip=?, "
                        + "current_proxy_id=?, items_json=?, proxies_json=?, rollback_json=?, fail_stage=?, fail_reason=?, "
                        + "rollback_status=?, cost_ms=?, start_time=?, finish_time=?, update_time=? WHERE id=?",
                t.status, t.stage, t.totalCount, t.processedCount, t.totalSteps, t.completedSteps, t.progressPercent,
                t.currentDeviceId, t.currentDeviceIp, t.currentProxyId, t.itemsJson, t.proxiesJson, t.rollbackJson,
                t.failStage, t.failReason, t.rollbackStatus, t.costMs, t.startTime, t.finishTime, t.updateTime, t.id);
    }

    private void persist(RuntimeState state) {
        Task task = state.task;
        task.stage = state.currentStage;
        task.itemsJson = json(state.items);
        task.proxiesJson = json(state.proxies);
        recalcProgress(task, true);
        persist(task);
    }

    private Task findById(Long id) {
        if (id == null || id <= 0) return null;
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM association_enable_task WHERE id = ? AND deleted = 0", id);
        return rows.isEmpty() ? null : toTask(rows.get(0));
    }

    private Task findByBatchId(String batchId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM association_enable_task WHERE batch_id = ? AND deleted = 0 LIMIT 1", batchId);
        return rows.isEmpty() ? null : toTask(rows.get(0));
    }

    private Task toTask(Map<String, Object> row) {
        Task t = new Task();
        t.id = num(row.get("id"));
        t.batchId = str(row.get("batch_id"));
        t.operatorName = str(row.get("operator_name"));
        t.locale = str(row.get("locale"));
        t.status = str(row.get("status"));
        t.stage = str(row.get("stage"));
        t.totalCount = (int) num(row.get("total_count"));
        t.processedCount = (int) num(row.get("processed_count"));
        t.totalSteps = (int) num(row.get("total_steps"));
        t.completedSteps = (int) num(row.get("completed_steps"));
        t.progressPercent = (int) num(row.get("progress_percent"));
        t.currentDeviceId = str(row.get("current_device_id"));
        t.currentDeviceIp = str(row.get("current_device_ip"));
        t.currentProxyId = str(row.get("current_proxy_id"));
        t.requestJson = str(row.get("request_json"));
        t.itemsJson = str(row.get("items_json"));
        t.proxiesJson = str(row.get("proxies_json"));
        t.rollbackJson = str(row.get("rollback_json"));
        t.failStage = str(row.get("fail_stage"));
        t.failReason = str(row.get("fail_reason"));
        t.rollbackStatus = firstNonBlank(str(row.get("rollback_status")), ROLLBACK_NONE);
        t.costMs = row.get("cost_ms") == null ? null : (int) num(row.get("cost_ms"));
        t.startTime = str(row.get("start_time"));
        t.finishTime = str(row.get("finish_time"));
        t.createTime = str(row.get("create_time"));
        t.updateTime = str(row.get("update_time"));
        return t;
    }

    // ───────────────────────── VO 转换 ─────────────────────────

    private Map<String, Object> toSubmitMap(Task task) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("taskId", String.valueOf(task.id));
        vo.put("batchId", task.batchId);
        vo.put("status", task.status);
        vo.put("createTime", task.createTime);
        return vo;
    }

    private Map<String, Object> toDetailMap(Task task) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("taskId", String.valueOf(task.id));
        vo.put("batchId", task.batchId);
        vo.put("status", task.status);
        vo.put("stage", task.stage);
        vo.put("totalCount", nvl(task.totalCount));
        vo.put("processedCount", nvl(task.processedCount));
        vo.put("totalSteps", nvl(task.totalSteps));
        vo.put("completedSteps", nvl(task.completedSteps));
        vo.put("progressPercent", nvl(task.progressPercent));
        vo.put("items", itemMaps(parseItems(task.itemsJson)));
        vo.put("proxies", proxyMaps(parseProxies(task.proxiesJson)));
        vo.put("failStage", task.failStage);
        vo.put("failReason", task.failReason);
        vo.put("rollbackStatus", isBlank(task.rollbackStatus) ? ROLLBACK_NONE : task.rollbackStatus);
        vo.put("rollbackFailures", rollbackMaps(parseRollbacks(task.rollbackJson)));
        vo.put("operatorName", task.operatorName);
        vo.put("createTime", task.createTime);
        vo.put("startTime", task.startTime);
        vo.put("finishTime", task.finishTime);
        vo.put("costMs", task.costMs);
        if (STATUS_RUNNING.equals(task.status)
                && (task.currentDeviceId != null || task.currentDeviceIp != null || task.currentProxyId != null)) {
            Map<String, Object> current = new LinkedHashMap<>();
            current.put("deviceId", task.currentDeviceId);
            current.put("deviceIp", task.currentDeviceIp);
            current.put("proxyId", task.currentProxyId);
            current.put("stage", task.stage);
            vo.put("current", current);
        } else {
            vo.put("current", null);
        }
        return vo;
    }

    private Map<String, Object> toSummaryMap(Task task) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("taskId", String.valueOf(task.id));
        vo.put("batchId", task.batchId);
        vo.put("status", task.status);
        vo.put("stage", task.stage);
        vo.put("totalCount", nvl(task.totalCount));
        vo.put("processedCount", nvl(task.processedCount));
        vo.put("totalSteps", nvl(task.totalSteps));
        vo.put("completedSteps", nvl(task.completedSteps));
        vo.put("progressPercent", nvl(task.progressPercent));
        vo.put("failStage", task.failStage);
        vo.put("failReason", task.failReason);
        vo.put("rollbackStatus", isBlank(task.rollbackStatus) ? ROLLBACK_NONE : task.rollbackStatus);
        vo.put("operatorName", task.operatorName);
        vo.put("createTime", task.createTime);
        vo.put("finishTime", task.finishTime);
        vo.put("costMs", task.costMs);
        return vo;
    }

    private List<Map<String, Object>> itemMaps(List<Item> items) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Item it : items) out.add(itemMap(it));
        return out;
    }

    private Map<String, Object> itemMap(Item it) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("deviceId", it.deviceId);
        m.put("deviceIp", it.deviceIp);
        m.put("accountIds", it.accountIds == null ? new ArrayList<>() : it.accountIds);
        m.put("accountNames", it.accountNames == null ? new ArrayList<>() : it.accountNames);
        m.put("proxyId", it.proxyId);
        m.put("proxyText", it.proxyText);
        m.put("accountStatus", it.accountStatus);
        m.put("proxyBindStatus", it.proxyBindStatus);
        m.put("status", it.status);
        m.put("failReason", it.failReason);
        return m;
    }

    private List<Map<String, Object>> proxyMaps(List<ProxyItem> proxies) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ProxyItem p : proxies) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("proxyId", p.proxyId);
            m.put("status", p.status);
            m.put("failReason", p.failReason);
            out.add(m);
        }
        return out;
    }

    private List<Map<String, Object>> rollbackMaps(List<RollbackFailure> failures) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (RollbackFailure f : failures) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", f.type);
            m.put("target", f.target);
            m.put("reason", f.reason);
            out.add(m);
        }
        return out;
    }

    // ───────────────────────── 审计日志 ─────────────────────────

    private void writeLog(Task task, List<Item> items, List<ProxyItem> proxies) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("action", "OFFICIAL_ENABLE");
            body.put("batchId", task.batchId);
            body.put("status", STATUS_SUCCESS.equals(task.status) ? "SUCCESS" : "FAILED");
            body.put("failStage", task.failStage);
            body.put("failReason", task.failReason);
            body.put("deviceCount", nvl(task.totalCount));
            body.put("bindCount", (int) items.stream().filter(i -> STEP_SUCCESS.equals(i.status)).count());
            body.put("accountCount", items.stream()
                    .mapToInt(i -> i.accountIds == null ? 0 : i.accountIds.size()).sum());
            body.put("proxyCount", proxies.size());
            body.put("costMs", task.costMs);
            List<Map<String, Object>> details = new ArrayList<>();
            for (Item item : items) {
                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("deviceId", item.deviceId);
                detail.put("deviceIp", item.deviceIp);
                detail.put("accountIds", item.accountIds == null ? new ArrayList<>() : new ArrayList<>(item.accountIds));
                detail.put("accountNames", item.accountNames == null ? new ArrayList<>() : new ArrayList<>(item.accountNames));
                detail.put("proxyId", item.proxyId);
                detail.put("proxyText", item.proxyText);
                boolean success = STEP_SUCCESS.equals(item.status);
                detail.put("status", success ? "SUCCESS" : "FAILED");
                detail.put("failReason", success ? null : firstNonBlank(item.failReason, task.failReason));
                details.add(detail);
            }
            body.put("details", details);
            auditLog.save(body, task.operatorName);
        } catch (Exception e) {
            log.error("写正式启用审计日志失败: taskId={}, batchId={}", task.id, task.batchId, e);
        }
    }

    // ───────────────────────── 解析 / 工具 ─────────────────────────

    private List<Item> parseItems(String json) {
        if (json == null || json.isBlank()) return new ArrayList<>();
        try {
            List<Item> list = om.readValue(json, new TypeReference<List<Item>>() {});
            return list == null ? new ArrayList<>() : list;
        } catch (Exception e) {
            log.warn("解析启用任务设备明细失败: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    private List<ProxyItem> parseProxies(String json) {
        if (json == null || json.isBlank()) return new ArrayList<>();
        try {
            List<ProxyItem> list = om.readValue(json, new TypeReference<List<ProxyItem>>() {});
            return list == null ? new ArrayList<>() : list;
        } catch (Exception e) {
            log.warn("解析启用任务代理明细失败: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    private List<RollbackFailure> parseRollbacks(String json) {
        if (json == null || json.isBlank()) return new ArrayList<>();
        try {
            List<RollbackFailure> list = om.readValue(json, new TypeReference<List<RollbackFailure>>() {});
            return list == null ? new ArrayList<>() : list;
        } catch (Exception e) {
            log.warn("解析启用任务回滚明细失败: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    private void markInterrupted(List<Item> items, List<ProxyItem> proxies, String reason) {
        String itemReason = trim(reason, MAX_ITEM_REASON_LENGTH);
        for (Item item : items) {
            boolean failed = false;
            if (STEP_RUNNING.equals(item.status)) { item.status = STEP_FAILED; failed = true; }
            if (STEP_RUNNING.equals(item.accountStatus)) { item.accountStatus = STEP_FAILED; failed = true; }
            if (STEP_RUNNING.equals(item.proxyBindStatus)) { item.proxyBindStatus = STEP_FAILED; failed = true; }
            if (failed && isBlank(item.failReason)) item.failReason = itemReason;
        }
        for (ProxyItem proxy : proxies) {
            if (STEP_RUNNING.equals(proxy.status)) {
                proxy.status = STEP_FAILED;
                if (isBlank(proxy.failReason)) proxy.failReason = itemReason;
            }
        }
    }

    private void setCurrent(Task task, String stage, String deviceId, String deviceIp, String proxyId) {
        task.stage = stage;
        task.currentDeviceId = deviceId;
        task.currentDeviceIp = deviceIp;
        task.currentProxyId = proxyId;
    }

    private void clearCurrent(Task task) {
        task.currentDeviceId = null;
        task.currentDeviceIp = null;
        task.currentProxyId = null;
    }

    private void recalcProgress(Task task, boolean capAt99) {
        int total = nvl(task.totalSteps);
        int done = nvl(task.completedSteps);
        int percent = total <= 0 ? 0 : (int) Math.floor(done * 100.0 / total);
        percent = Math.min(capAt99 ? 99 : 100, Math.max(0, percent));
        task.progressPercent = percent;
    }

    private int costMs(Task task, String finish) {
        String start = task.startTime != null ? task.startTime : task.createTime;
        if (start == null || finish == null) return 0;
        try {
            long ms = Duration.between(LocalDateTime.parse(start, TIME_FMT), LocalDateTime.parse(finish, TIME_FMT)).toMillis();
            return (int) Math.min(Integer.MAX_VALUE, Math.max(0, ms));
        } catch (Exception e) {
            return 0;
        }
    }

    private boolean isTimeoutException(Throwable e) {
        Throwable cause = e;
        int depth = 0;
        while (cause != null && depth < 10) {
            if (cause instanceof SocketTimeoutException || cause instanceof InterruptedIOException) return true;
            String className = cause.getClass().getSimpleName();
            String message = cause.getMessage();
            if (className.contains("Timeout")
                    || (message != null && (message.contains("timed out") || message.contains("Timeout")))) {
                return true;
            }
            cause = cause.getCause();
            depth++;
        }
        return false;
    }

    private List<String> parseStatuses(String status) {
        if (status == null || status.isBlank()) return new ArrayList<>();
        return Arrays.stream(status.split(","))
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .map(s -> s.toUpperCase(Locale.ROOT))
                .filter(ALL_STATUSES::contains)
                .distinct()
                .toList();
    }

    private Long parseTaskId(String taskId) {
        String trimmed = trimToNull(taskId, 64);
        if (trimmed == null) return null;
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String currentUsername() {
        try {
            return trimToNull(SecurityUtils.getUsername(), 64);
        } catch (Exception e) {
            return null;
        }
    }

    private String json(Object value) {
        try {
            return om.writeValueAsString(value);
        } catch (Exception e) {
            log.warn("序列化启用任务数据失败: {}", e.getMessage());
            return "[]";
        }
    }

    private Map<String, Object> asMap(Object o) {
        if (o instanceof Map<?, ?> mm) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : mm.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
            return out;
        }
        if (o == null) return new LinkedHashMap<>();
        return om.convertValue(o, new TypeReference<LinkedHashMap<String, Object>>() {});
    }

    private List<String> strings(Object raw) {
        if (!(raw instanceof Collection<?> c)) return new ArrayList<>();
        List<String> out = new ArrayList<>();
        for (Object x : c) out.add(x == null ? "" : String.valueOf(x));
        return out;
    }

    private List<String> distinctStrings(Object raw) {
        if (!(raw instanceof Collection<?> c)) return new ArrayList<>();
        List<String> out = new ArrayList<>();
        for (Object x : c) {
            if (x == null) continue;
            String s = String.valueOf(x).trim();
            if (!s.isEmpty() && !out.contains(s)) out.add(s);
        }
        return out;
    }

    private static int nvl(Integer value) {
        return value == null ? 0 : value;
    }

    private static long num(Object o) {
        if (o == null) return 0;
        try {
            return new java.math.BigDecimal(String.valueOf(o).trim()).longValue();
        } catch (Exception e) {
            return 0;
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String firstNonBlank(String a, String b) {
        return !isBlank(a) ? a : (b == null ? "" : b);
    }

    private static String trim(String value, int maxLength) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty()) return null;
        return v.length() <= maxLength ? v : v.substring(0, maxLength);
    }

    private static String trimToNull(String value, int maxLength) {
        return trim(value, maxLength);
    }

    // ───────────────────────── 内部类型 ─────────────────────────

    public static class Item {
        public String deviceId;
        public String deviceIp;
        public List<String> accountIds = new ArrayList<>();
        public List<String> accountNames = new ArrayList<>();
        public String proxyId;
        public String proxyText;
        public String accountStatus = STEP_PENDING;
        public String proxyBindStatus = STEP_PENDING;
        public String status = STEP_PENDING;
        public String failReason;
    }

    public static class ProxyItem {
        public String proxyId;
        public String status = STEP_PENDING;
        public String failReason;
    }

    public static class RollbackFailure {
        public String type;
        public String target;
        public String reason;
    }

    private static class Task {
        long id;
        String batchId;
        String operatorName;
        String locale;
        String status;
        String stage;
        int totalCount;
        int processedCount;
        int totalSteps;
        int completedSteps;
        int progressPercent;
        String currentDeviceId;
        String currentDeviceIp;
        String currentProxyId;
        String requestJson;
        String itemsJson;
        String proxiesJson;
        String rollbackJson;
        String failStage;
        String failReason;
        String rollbackStatus;
        Integer costMs;
        String startTime;
        String finishTime;
        String createTime;
        String updateTime;
    }

    private static class NormalizedRequest {
        final String batchId;
        final Map<String, Object> normalized;
        final List<Map<String, Object>> normalizedDevices;
        final List<Item> items;
        final List<ProxyItem> proxies;
        final int totalSteps;

        NormalizedRequest(String batchId, Map<String, Object> normalized, List<Item> items,
                          List<ProxyItem> proxies, int totalSteps) {
            this.batchId = batchId;
            this.normalized = normalized;
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> devices = (List<Map<String, Object>>) normalized.get("deviceEnables");
            this.normalizedDevices = devices == null ? new ArrayList<>() : devices;
            this.items = items;
            this.proxies = proxies;
            this.totalSteps = totalSteps;
        }
    }

    private static class RuntimeState {
        final Task task;
        final List<Item> items;
        final List<ProxyItem> proxies;
        final List<RollbackItem> rollbackItems = new ArrayList<>();
        String currentStage;
        String currentDeviceLabel = "";
        int currentItemIndex = -1;
        int currentProxyIndex = -1;

        RuntimeState(Task task, List<Item> items, List<ProxyItem> proxies) {
            this.task = task;
            this.items = items;
            this.proxies = proxies;
        }
    }

    private static class RollbackItem {
        String type;
        String deviceId;
        List<String> accountIds;
        String proxyId;

        static RollbackItem account(String deviceId, List<String> accountIds) {
            RollbackItem item = new RollbackItem();
            item.type = RB_ACCOUNT;
            item.deviceId = deviceId;
            item.accountIds = new ArrayList<>(accountIds);
            return item;
        }

        static RollbackItem proxyBind(String proxyId, String deviceId) {
            RollbackItem item = new RollbackItem();
            item.type = RB_PROXY_BIND;
            item.proxyId = proxyId;
            item.deviceId = deviceId;
            return item;
        }

        static RollbackItem proxyEnable(String proxyId) {
            RollbackItem item = new RollbackItem();
            item.type = RB_PROXY_ENABLE;
            item.proxyId = proxyId;
            return item;
        }

        String target() {
            return switch (type) {
                case RB_ACCOUNT -> deviceId;
                case RB_PROXY_BIND -> deviceId + "/" + proxyId;
                case RB_PROXY_ENABLE -> proxyId;
                default -> "";
            };
        }
    }
}
