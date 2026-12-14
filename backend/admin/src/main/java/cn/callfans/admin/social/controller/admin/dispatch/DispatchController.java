package cn.callfans.admin.social.controller.admin.dispatch;

import cn.callfans.admin.websocket.DevicePoolWebSocketHandler;
import cn.callfans.admin.websocket.DeviceStatusNumWebSocketHandler;
import cn.callfans.admin.websocket.JobTaskWebSocketHandler;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.utils.DeviceMessageUtils;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.social.api.config.api.dto.dispatch.*;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.service.dispatch.DispatchCoreService;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.callfans.social.api.config.api.vo.dispatch.*;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.LiveRoomViewerCache;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.WaterLevelLogPersistenceService;
import cn.callfans.social.api.config.server.listener.excel.utils.ExcelContextUtil;
import cn.callfans.social.api.config.server.service.briefing.ProjectBriefingExportService;
import cn.callfans.social.api.config.server.service.screenshot.ProjectScreenshotExportService;
import cn.hutool.core.util.ObjectUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;


/**
 * 调度中心控制器
 *
 * @author lijingao
 */
@RestController
@RequestMapping("/social/dispatch")
@Slf4j
public class DispatchController {

    @Resource
    private DispatchCoreService dispatchCoreService;

    @Resource
    private DeviceStatusNumWebSocketHandler deviceStatusNumWebSocketHandler;

    @Resource
    private DevicePoolWebSocketHandler devicePoolWebSocketHandler;

    @Resource
    private JobTaskWebSocketHandler jobTaskWebSocketHandler;

    @Resource
    private ProjectBriefingExportService projectBriefingExportService;

    @Resource
    private ProjectScreenshotExportService projectScreenshotExportService;

    /**
     * Redis 模板 —— 仅供直播间结束"继续"接口 DEL 倒计时 key 使用。
     */
    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * JSON 序列化器 —— 仅供直播间结束"继续"接口构造 LiveRoomViewerCache 缓存项用。
     */
    @Resource
    private ObjectMapper objectMapper;

    /**
     * 水位日志入库服务 —— 继续接口调 {@link WaterLevelLogPersistenceService#persistContinue}，
     * 内部 INSERT 一条仅含 continueTime 的日志行 + 发布 {@code WaterLevelPushEvent} 事件推 WS。
     */
    @Resource
    private WaterLevelLogPersistenceService waterLevelLogPersistenceService;

    /**
     * 设备池命令服务 —— 人工调度禁用/启用。
     */
    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.DevicePoolCommandService devicePoolCommandService;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    /**
     * 新增项目
     *
     * @param dto 新增项目参数
     * @return 新增项目id
     */
    @PostMapping("/add")
    public AjaxResult<String> add(@RequestBody ProjectAddDTO dto) {
        String result = dispatchCoreService.add(dto);
        return AjaxResult.success(null,result);
    }

    /**
     * 项目分页
     *
     * @param dto 项目分页查询参数
     * @return 项目分页结果
     */
    @PostMapping("/page")
    public AjaxResult<Page<ProjectPageVO>> page(@RequestBody ProjectPageDTO dto) {
        Page<ProjectPageVO> page = dispatchCoreService.page(dto);
        return AjaxResult.success(page);
    }

    /**
     * 项目集合
     *
     * @param dto 项目列表查询参数
     * @return 项目列表
     */
    @PostMapping("/list")
    public AjaxResult<List<ProjectPageVO>> queryList(@RequestBody ProjectListDTO dto) {
        List<ProjectPageVO> list = dispatchCoreService.queryList(dto);
        return AjaxResult.success(list);
    }

    /**
     * 编辑项目
     *
     * @param dto 项目编辑参数
     * @return 操作结果
     */
    @PutMapping("/edit")
    public AjaxResult<?> edit(@RequestBody ProjectEditDTO dto) {
        dispatchCoreService.edit(dto);
        deviceStatusNumWebSocketHandler.broadcastByProjectId(dto.getProjectId(), null);
        devicePoolWebSocketHandler.broadcastByProjectId(dto.getProjectId(), null);
        return AjaxResult.success();
    }

    /**
     * 删除项目
     *
     * @param dto 项目删除参数
     * @return 操作结果
     */
    @DeleteMapping("/delete")
    public AjaxResult<?> delete(@RequestBody ProjectDelOrQueryDTO dto) {
        dispatchCoreService.delete(dto.getProjectId());
        return AjaxResult.success();
    }

    /**
     * 项目详情
     *
     * @param dto 项目详情查询参数
     * @return 项目详情
     */
    @PostMapping("/detail")
    public AjaxResult<ProjectPageVO> detail(@RequestBody ProjectDelOrQueryDTO dto) {
        ProjectPageVO detail = dispatchCoreService.detail(dto.getProjectId());
        return AjaxResult.success(detail);
    }


    /**
     * 查询设备
     * <p>
     * 默认按当前登录用户维度过滤账号：先查 {@code social_user_account} 得到该用户分配的账号集，
     * 再用账号去收窄设备池；管理员（userId = 1L）跳过此过滤，看全部账号对应设备。
     * userId 由 Service 端通过 {@code SecurityUtils.getUserId()} 直接读取 —— 不走 DTO，避免外部伪造越权。
     * </p>
     */
    @PostMapping("/queryDevicePool")
    public AjaxResult<Page<ProjectDevicePoolVO>> queryDevicePool(@RequestBody ProjectDevicePoolQueryDTO dto) {
        Page<ProjectDevicePoolVO> page = dispatchCoreService.queryDevicePool(dto);
        return AjaxResult.success(page);
    }

    /**
     * 移除任务
     *
     * @param dto 移除任务参数
     * @return 操作结果
     */
    @DeleteMapping("/removeTask")
    public AjaxResult<?> removeTask(@RequestBody ProjectRemoveTaskDTO dto) {
        dispatchCoreService.removeTask(dto);
        return AjaxResult.success();
    }

    /**
     * 分配挂载
     *
     * @param dto 项目分配参数
     * @return 操作结果
     */
    @PostMapping("/allocate")
    public AjaxResult<?> allocate(@RequestBody ProjectAllocateDTO dto) {
        dispatchCoreService.allocate(dto);
        return AjaxResult.success();
    }

    /**
     * 暂停任务
     *
     * @param dto 任务停止参数
     * @return 操作结果
     */
    @PostMapping("/pauseTask")
    public AjaxResult<?> pauseTask(@RequestBody ProjectStopTaskDTO dto) {
        dispatchCoreService.pauseTask(dto);
        return AjaxResult.success();
    }

    /**
     * 新增事件
     *
     * @param dto 事件新增参数
     * @return 新增事件信息
     */
    @PostMapping("/addEvent")
    public AjaxResult<DispatchEventVO> addEvent(@RequestBody DispatchEventAddDTO dto) {
        DispatchEventVO result = dispatchCoreService.addEvent(dto);
        return AjaxResult.success(result);
    }

    /**
     * 删除事件
     *
     * @param dto 事件删除参数
     * @return 操作结果
     */
    @DeleteMapping("/deleteEvent")
    public AjaxResult<?> deleteEvent(@RequestBody DispatchEventDelDTO dto) {
        dispatchCoreService.deleteEvent(dto);
        return AjaxResult.success();
    }

    /**
     * 修改事件
     *
     * @param dto 事件更新参数
     * @return 操作结果
     */
    @PostMapping("/updateEvent")
    public AjaxResult<?> updateEvent(@RequestBody DispatchEventUpdateDTO dto) {
        dispatchCoreService.updateEvent(dto);
        return AjaxResult.success();
    }

    /**
     * 批量编辑事件
     *
     * @param dto 批量事件更新参数
     * @return 操作结果
     */
    @PostMapping("/batchUpdateEvent")
    public AjaxResult<?> batchUpdateEvent(@RequestBody DispatchEventBatchUpdateDTO dto) {
        String skipMessage = dispatchCoreService.batchUpdateEvent(dto);
        return skipMessage == null ? AjaxResult.success() : AjaxResult.success(skipMessage);
    }

    /**
     * 查询事件列表
     *
     * @param dto 事件查询参数
     * @return 事件列表
     */
    @PostMapping("/queryEventList")
    public AjaxResult<List<DispatchEventVO>> queryEventList(@RequestBody DispatchEventQueryDTO dto) {
        List<DispatchEventVO> list = dispatchCoreService.queryEventList(dto);
        return AjaxResult.success(list);
    }

    /**
     * 撤回最近一次操作
     *
     * @param dto 项目参数
     * @return 操作结果
     */
    @PostMapping("/revokeEvent")
    public AjaxResult<?> revokeEvent(@RequestBody ProjectDelOrQueryDTO dto) {
        // 栈空：success + msg=「没有可撤销的操作」（前端按 msg 区分）；有执行：success()
        if (!dispatchCoreService.revokeEvent(dto.getProjectId())) {
            return AjaxResult.success("dispatch.event.revoke.empty");
        }
        return AjaxResult.success();
    }

    /**
     * 重做（撤销的反向操作）：恢复最近一次被撤销的状态；redo 栈空时无操作。
     * 请求体与响应同 {@code /revokeEvent}。
     */
    @PostMapping("/redoEvent")
    public AjaxResult<?> redoEvent(@RequestBody ProjectDelOrQueryDTO dto) {
        if (!dispatchCoreService.redoEvent(dto.getProjectId())) {
            return AjaxResult.success("dispatch.event.redo.empty");
        }
        return AjaxResult.success();
    }

    /**
     * 复制项目（基础配置 / 设备池 / 默认策略 / 时间轴事件）。
     *
     * @return 新项目 id
     */
    @PostMapping("/copyProject")
    public AjaxResult<String> copyProject(@RequestBody Map<String, Object> body) {
        String projectId = body.get("projectId") == null ? null : String.valueOf(body.get("projectId"));
        String projectName = body.get("projectName") == null ? null : String.valueOf(body.get("projectName"));
        return AjaxResult.success(null, dispatchCoreService.copyProject(projectId, projectName));
    }

    /**
     * 查询项目级默认策略（behaviorStrategy / riskStrategy / contentStrategy）。
     */
    @PostMapping("/queryProjectStrategy")
    public AjaxResult<Map<String, Object>> queryProjectStrategy(@RequestBody ProjectDelOrQueryDTO dto) {
        return AjaxResult.success(dispatchCoreService.queryProjectStrategy(dto.getProjectId()));
    }

    /**
     * 保存项目级默认策略（对之后新建的事件生效）。body: {projectId, strategy:{behaviorStrategy,riskStrategy,contentStrategy}}
     */
    @PostMapping("/saveProjectStrategy")
    @SuppressWarnings("unchecked")
    public AjaxResult<Void> saveProjectStrategy(@RequestBody Map<String, Object> body) {
        String projectId = body.get("projectId") == null ? null : String.valueOf(body.get("projectId"));
        Object strategy = body.get("strategy");
        dispatchCoreService.saveProjectStrategy(projectId,
                strategy instanceof Map<?, ?> m ? (Map<String, Object>) m : null);
        return AjaxResult.success();
    }

    /**
     * 查询项目执行时间
     *
     * @param dto 项目参数
     * @return 项目执行时间信息
     */
    @PostMapping("/queryProjectTime")
    public AjaxResult<ProjectTimeVO> queryProjectTime(@RequestBody ProjectDelOrQueryDTO dto) {
        ProjectTimeVO vo = dispatchCoreService.queryProjectTime(dto.getProjectId());
        return AjaxResult.success(vo);
    }

    /**
     * 项目开始
     *
     * @param dto 项目参数
     * @return 操作结果
     */
    @PostMapping("/start")
    public AjaxResult<?> start(@RequestBody ProjectDelOrQueryDTO dto) {
        dispatchCoreService.start(dto.getProjectId());
        return AjaxResult.success();
    }

    /**
     * 事件暂停
     *
     * @param dto 事件参数
     * @return 操作结果
     */
    @PostMapping("/stop")
    public AjaxResult<?> stop(@RequestBody DispatchEventDelDTO dto) {
        dispatchCoreService.stopEvent(dto.getEventId());
        return AjaxResult.success();
    }

    /**
     * 事件继续
     *
     * @param dto 事件参数
     * @return 操作结果
     */
    @PostMapping("/continue")
    public AjaxResult<?> continueProject(@RequestBody DispatchEventDelDTO dto) {
        dispatchCoreService.continueEvent(dto.getEventId());
        return AjaxResult.success();
    }

    /**
     * 紧急终止
     *
     * @param dto 项目参数
     * @return 操作结果
     */
    @PostMapping("/terminate")
    public AjaxResult<?> terminate(@RequestBody ProjectDelOrQueryDTO dto) {
        try {
            dispatchCoreService.terminate(dto.getProjectId());
        } catch (Exception e) {
            log.error("紧急终止接口: 终止项目异常, projectId={}", dto.getProjectId(), e);
            return AjaxResult.error("终止项目失败: " + DeviceMessageUtils.sanitize(e.getMessage()));
        }
        // 推送设备池 + 任务 WS 实时刷新（设备状态变 IDLE、任务全部 CANCEL）
        pushAfterProjectLifecycle(dto.getProjectId());
        return AjaxResult.success();
    }

    /**
     * 直播间结束"继续"接口 —— 前端在收到 WS 推送的 {@code isOver=true} 时弹框，
     * 用户选择"继续"则调用本接口重新倒计时 15 分钟（不会立即终止项目）。
     * <p>
     * 行为：
     * <ol>
     *     <li>DEL 旧的 {@link RedisKeyUtils#LIVE_ROOM_OVER_COUNTDOWN} 倒计时 key
     *         （取消首轮 15 分钟倒计时）；</li>
     *     <li>SET {@link RedisKeyUtils#LIVE_ROOM_OVER_CONTINUE} = "1"
     *         （标记用户已确认，继续期间不再输出 {@code isOver=true}）；</li>
     *     <li>SET 新的 {@link RedisKeyUtils#LIVE_ROOM_OVER_COUNTDOWN} = 当前时间戳
     *         （重启倒计时：距 now 15 分钟后才会被 Job 终止）；</li>
     *     <li>调 {@link WaterLevelLogPersistenceService#persistContinue}：
     *         内部 INSERT 一条仅含 {@code continue_time} 的水位日志行 + 发布
     *         {@code WaterLevelPushEvent} 事件推 WS（与 {@code persistOneMinute}
     *         写库后发 {@code DispatchEventChangedEvent} 模式一致）。</li>
     * </ol>
     * 仅接收 {@link ProjectDelOrQueryDTO#getProjectId()}。
     */
    @PostMapping("/liveOverContinue")
    public AjaxResult<Boolean> liveOverContinue(@RequestBody ProjectDelOrQueryDTO dto) {
        String projectId = dto.getProjectId();
        if (projectId == null || projectId.isBlank()) {
            return AjaxResult.error("projectId 不能为空");
        }
        DispatchProject dispatchProject = dispatchProjectRepository.getService().getById(dto.getProjectId());
        // ★ 修复：取 Redis TTL 用的 minutes 必须用"参数优先，DB 兜底"，永远不要 fallback 15。
        //   旧实现直接用 dto.getLiveRoomOverCountdownMinutes()，dto 没传时被下面 updateById 写成 null
        //   → Job 读 project 也是 null → 按 15 分钟 fallback → 用户配的 1 分钟完全失效。
        //   新逻辑：
        //     1) dto 传了非 null 正数 → 直接用 dto 的值（覆盖 DB 也要这个值）；
        //     2) dto 没传（null） → 保留 DB 现值（不覆盖 DB），TTL 用 DB 现值；
        //     3) dto 传了 null 或 ≤ 0 → 视为无效，保留 DB 现值；
        //     4) DB 也没配（null/≤ 0）→ 抛错给前端（前端不传分钟数无法继续）。
        Integer minutesForTtl;
        if (dto.getLiveRoomOverCountdownMinutes() != null && dto.getLiveRoomOverCountdownMinutes() > 0) {
            // dto 有效 → 用 dto 的值，并写回 DB
            minutesForTtl = dto.getLiveRoomOverCountdownMinutes();
            if (ObjectUtil.isNotEmpty(dispatchProject)) {
                dispatchProject.setLiveRoomOverCountdownMinutes(dto.getLiveRoomOverCountdownMinutes());
                dispatchProjectRepository.getService().updateById(dispatchProject);
            }
        } else if (ObjectUtil.isNotEmpty(dispatchProject)
                && dispatchProject.getLiveRoomOverCountdownMinutes() != null
                && dispatchProject.getLiveRoomOverCountdownMinutes() > 0) {
            // dto 没传 / 无效 → 用 DB 现值，不覆盖
            minutesForTtl = dispatchProject.getLiveRoomOverCountdownMinutes();
        } else {
            // dto 无效 + DB 也没配 → 无法继续（之前这里 fallback 15 与用户配 1 分钟的意图冲突）
            log.error("直播间结束继续接口: dto 与 DB 均未配置有效的 liveRoomOverCountdownMinutes, projectId={}, dtoMinutes={}, dbMinutes={}",
                    projectId,
                    dto.getLiveRoomOverCountdownMinutes(),
                    ObjectUtil.isNotEmpty(dispatchProject) ? dispatchProject.getLiveRoomOverCountdownMinutes() : null);
            return AjaxResult.error("未配置有效的直播倒计时分钟数,请在编辑项目时设置");
        }
        String countdownKey = RedisKeyUtils.LIVE_ROOM_OVER_COUNTDOWN + projectId;
        String continueKey = RedisKeyUtils.LIVE_ROOM_OVER_CONTINUE + projectId;
        long now = System.currentTimeMillis();
        String continueTime = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        try {
            // ★ 修复：先 SET continueKey（标记用户已确认）→ 再 SET countdownKey（重启 N 分钟）。
            //   旧实现 DEL → SET 之间存在窗口，分钟内 WS 推送看到 isOver=true 且 hasKey=false
            //   会把 countdownKey 写成它自己的时间点，造成倒计时起点偏后甚至在外部又覆盖一次。
            //   现在先标记 continueKey，WS 推送读到该标记后就不会再写 countdownKey（见
            //   WaterLevelWebSocketHandler#attachLiveRoomOverFlag 新增的 continueKey 检查）。
            //   oldCountdownExisted 用 hasKey 取（DEL 会留下窗口，不必要）。
            Boolean oldCountdownExisted = redisTemplate.hasKey(countdownKey);
            redisTemplate.opsForValue().set(continueKey, "1");
            // ★ 修复：countdownKey TTL 用 minutesForTtl（参数优先，DB 兜底，无任何 fallback）+ 90s 缓冲。
            //   旧实现 set 不带 TTL，Redis 不会自动过期 → Job 必须 DEL 才能清理；
            //   如果中途 WS Handler 清 key 失败、Job 又恰好没扫到，countdownKey 会一直留着
            //   直到下一次 isOver=true 事件复活它，与用户预期"点继续后 N 分钟必结束"不符。
            //   现在用项目实际配置的分钟数乘 60s 作为 TTL，让 Redis 自身能在到点后自动清理 key；
            //   Job 仍按原逻辑在 TTL 到期前扫描到 key 并触发 terminate，然后 DEL key。
            //   ★ 加 90s 缓冲的原因：Job 是 @Scheduled cron "0 * * * * ?" 每分钟第 0 秒跑，
            //   1 分钟项目如果不加缓冲，10:01 用户点继续 → 10:02:00 TTL 到期 key 消失 →
            //   Job 在 10:02:00 那一轮扫不到 key → 项目永远不会被终止。
            //   加 90s 后 TTL=10:02:30 过期，Job 在 10:02:00 那一轮仍能扫到（elapsed=60s >= windowMs=60s）
            //   → 触发终止 → DEL key。最大终止延迟：1~2 分钟（取决于 :00 跑 Job 的时点）。
            //   若要更精确，可改为 Redis Keyspace Notifications 实时监听过期事件（方案 C），
            //   或把 Job 改成每 10s 跑一次（方案 B）。
            final long TTL_BUFFER_SECONDS = 90L;
            java.time.Duration ttl = java.time.Duration.ofMinutes(minutesForTtl).plusSeconds(TTL_BUFFER_SECONDS);
            redisTemplate.opsForValue().set(countdownKey, now, ttl);
            log.info("直播间结束继续接口: 重启 {} 分钟倒计时(Redis TTL={}s = {}min + 90s 缓冲), projectId={}, oldCountdownExisted={}, newCountdownAt={}, continueTime={}",
                    minutesForTtl, ttl.getSeconds(), minutesForTtl, projectId, oldCountdownExisted, now, continueTime);
            // 入库 + 推 WS 由 service 一条龙完成；失败仅记日志（service 内部已 try-catch）
            waterLevelLogPersistenceService.persistContinue(Long.valueOf(projectId), continueTime);

            // ★ 新增：往 LIVE_ROOM_VIEWER_COUNT LIST RPUSH 一条 isOver=false 的快照，
            //   让所有读该缓存的下游（RemoteControlWebSocketHandler / WaterLevelTaskManager /
            //   LiveRoomViewerMonitorJobHandler 等）立刻拿到"刚刚用户点击继续"的信号。
            //   viewerCount / timestamp 取缓存最新一条作模板，缓存空则用 now+0 兜底。
            //   ★ 必须 push 裸 JSON 字节，不能走 redisTemplate 的 value 序列化器：
            //   - 外部上报方写的是裸 JSON 字符串，LiveRoomViewerCache.readList 用 Jackson 反序列化；
            //   - RedisTemplate 的 value 序列化器是 FastJson2JsonRedisSerializer (WriteClassName 强制开启)，
            //     即使 push String 也会被包成 {"@type":"java.lang.String",...}，
            //     Jackson 反序列化 Cache 类时会丢掉 viewerCount 等字段。
            //   - 用 RedisCallback 直接操作底层 connection 写原始 UTF-8 字节，与上游数据格式一致。
            //   ★ remark 字段标记"项目继续添加"——纯内部标记，不返回给前端；
            //     下游 Jackson 反序列化 Cache 类（无 remark 字段）时默认 ignoreUnknown=true，无副作用。
            //   ★ 修复：不再写 isOver=false 字段。persistOneMinute 聚合时取最新 50 条有 isOver 字段的
            //     缓存做"任一条 isOver=false 则本分钟写 false"判定；如果这条 RPUSH 写 false，
            //     下一分钟 persistOneMinute 写 DB isOver=false → WS Handler 读最新一条 dbIsOver=false
            //     进入 (dbHasIsOverField && !isOver) 分支 → DEL LIVE_ROOM_OVER_COUNTDOWN 和
            //     LIVE_ROOM_OVER_CONTINUE → LiveRoomOverCountdownJob 永远扫不到 key → 项目永不终止。
            //   不写 isOver 字段（保持 null）后：
            //     - persistOneMinute 聚合时 .filter(c -> c.isOver != null) 会过滤掉这条
            //     - RemoteControlWebSocketHandler 读到 cache.isOver=null → liveRoomStatus="LIVE"
            //       （与"用户已点继续，暂不结束"的语义一致）
            //     - Cache.isOver 注释为可选字段，下游按 Boolean.TRUE.equals(cache.isOver) 判空，无副作用。
            try {
                LiveRoomViewerCache.Cache template = LiveRoomViewerCache.readLatest(
                        redisTemplate, objectMapper, Long.valueOf(projectId));
                Map<String, Object> pushItem = new LinkedHashMap<>();
                pushItem.put("viewerCount", template != null && template.viewerCount != null
                        ? template.viewerCount : 0);
                pushItem.put("timestamp", template != null && template.timestamp != null
                        ? template.timestamp : now);
                // ★ 不写 isOver 字段，让 persistOneMinute 聚合时跳过这条（见上方注释）
                pushItem.put("remark", "该缓存由项目继续接口添加");
                final String viewerCacheKey = RedisKeyUtils.LIVE_ROOM_VIEWER_COUNT + projectId;
                final String json = objectMapper.writeValueAsString(pushItem);
                redisTemplate.execute((org.springframework.data.redis.core.RedisCallback<Object>) connection ->
                        connection.listCommands().rPush(viewerCacheKey.getBytes(StandardCharsets.UTF_8),
                                json.getBytes(StandardCharsets.UTF_8)));
                log.info("直播间结束继续接口: 已 RPUSH 内部标记到 LIVE_ROOM_VIEWER_COUNT（无 isOver 字段，避免污染 persistOneMinute 聚合）, projectId={}, viewerCount={}, timestamp={}",
                        projectId, pushItem.get("viewerCount"), pushItem.get("timestamp"));
            } catch (Exception pushEx) {
                // 缓存推送失败不影响主流程（DB 已入库、WS 已推、Redis 倒计时 key 已 SET）
                log.warn("直播间结束继续接口: RPUSH LIVE_ROOM_VIEWER_COUNT 失败, projectId={}", projectId, pushEx);
            }

            return AjaxResult.success(true);
        } catch (Exception e) {
            log.error("直播间结束继续接口: 处理异常, projectId={}", projectId, e);
            return AjaxResult.error("继续失败: " + DeviceMessageUtils.sanitize(e.getMessage()));
        }
    }

    /**
     * 事件终止
     *
     * @param dto 事件参数
     * @return 操作结果
     */
    @PostMapping("/eventTerminated")
    public AjaxResult<?> TerminationEvent(@RequestBody DispatchEventDelDTO dto) {
        dispatchCoreService.TerminationEvent(dto.getEventId());
        return AjaxResult.success();
    }

    /**
     * 刷新运行次数
     *
     * @param dto 项目刷新参数
     * @return 刷新后的运行次数
     */
    @PostMapping("/refreshRunCount")
    public AjaxResult<String> refreshRunCount(@RequestBody ProjectRefreshDTO dto) {
        String num = dispatchCoreService.refreshRunCount(dto);
        return AjaxResult.success(null, num);
    }

    /**
     * 获取待命池设备
     *
     * @param dto 项目设备查询参数
     * @return 设备待命池分页
     */
    @PostMapping("/getDevicePool")
    public AjaxResult<Page<DevicePoolVO>> getDevicePool(@RequestBody ProjectDeviceQueryDTO dto) {
        Page<DevicePoolVO> devicePools = dispatchCoreService.getDevicePool(dto);
        return AjaxResult.success(devicePools);
    }

    /**
     * 获取设备状态数量
     *
     * @param dto 项目设备查询参数
     * @return 各设备状态计数
     */
    @PostMapping("/getDeviceStatusNum")
    public AjaxResult<DeviceStatusNumVO> getDeviceStatusNum(@RequestBody ProjectDeviceQueryDTO dto) {
        DeviceStatusNumVO vo = dispatchCoreService.getDeviceStatusNum(dto);
        return AjaxResult.success(vo);
    }

    /**
     * 查询项目配置字段
     *
     * @param dto 项目参数
     * @return 项目配置列表
     */
    @PostMapping("/queryProjectConfig")
    public AjaxResult<List<ProjectConfigVO>> queryProjectConfig(@RequestBody ProjectDelOrQueryDTO dto) {
        List<ProjectConfigVO> list = dispatchCoreService.queryProjectConfig(dto.getProjectId());
        return AjaxResult.success(list);
    }

    /**
     * 数据统计
     *
     * @param dto 项目参数
     * @return 项目数据统计结果
     */
    @PostMapping("/dataStatistics")
    public AjaxResult<DataStatisticsVO> dataStatistics(@RequestBody ProjectDelOrQueryDTO dto) {
        DataStatisticsVO vo = dispatchCoreService.dataStatistics(dto.getProjectId());
        return AjaxResult.success(vo);
    }

    /**
     * 根据事件查询设备待命池列表
     *
     * @param dto 项目设备查询参数（按事件过滤）
     * @return 设备待命池分页
     */
    @PostMapping("/queryDevicePoolByEvent")
    public AjaxResult<Page<DevicePoolVO>> queryDevicePoolByEvent(@RequestBody ProjectDeviceByEventQueryDTO dto) {
        Page<DevicePoolVO> devicePools = dispatchCoreService.queryDevicePoolByEvent(dto);
        return AjaxResult.success(devicePools);
    }

    /**
     * 修改水位
     *
     * @param dto 水位更新参数
     * @return 操作结果
     */
    @PostMapping("/updateWaterLevel")
    public AjaxResult<?> updateWaterLevel(@RequestBody DispatchWaterLevelUpdateDTO dto) {
        dispatchCoreService.updateWaterLevel(dto);
        return AjaxResult.success();
    }

    /**
     * 移除单个水位阶梯点 —— 按子表 social_dispatch_water_level_config_det 主键 ID 逻辑删除。
     * <p>
     * 幂等：id 不存在或已删除均视为成功。前端调用后建议重新调 detail 接口刷新 waterLevelSteps。
     */
    @DeleteMapping("/removeWaterLevelStep")
    public AjaxResult<?> removeWaterLevelStep(@RequestBody DispatchWaterLevelStepDelDTO dto) {
        dispatchCoreService.removeWaterLevelStep(dto);
        return AjaxResult.success();
    }

    /**
     * 事件和设备解绑
     *
     * @param dto 解绑参数
     * @return 操作结果
     */
    @PostMapping("/unbind")
    public AjaxResult<?> unbind(@RequestBody DispatchUnbindDTO dto) {
        dispatchCoreService.unbind(dto);
        return AjaxResult.success();
    }

    /**
     * 项目暂停
     * <p>
     * 设备状态差异化调整（异步段处理）：
     * EXCEPTION 设备不动；ACTIVE 设备按本项目 FAIL/TIMEOUT 任务数决定 →
     * EXCEPTION / → IDLE；IDLE/QUEUE/DISABLED 设备不动。
     */
    @PostMapping("/pauseProject")
    public AjaxResult<?> pauseProject(@RequestBody ProjectDelOrQueryDTO dto) {
        dispatchCoreService.pauseProject(dto);
        // 推送设备池 + 任务 WS 实时刷新（任务全部 CANCEL/PAUSED；设备状态按规则变更）
        pushAfterProjectLifecycle(dto.getProjectId());
        return AjaxResult.success();
    }

    /**
     * 项目继续
     *
     * @param dto 项目参数
     * @return 操作结果
     */
    @PostMapping("/continueProject")
    public AjaxResult<?> continueProject(@RequestBody ProjectDelOrQueryDTO dto) {
        dispatchCoreService.continueProject(dto.getProjectId());
        return AjaxResult.success();
    }

    /**
     * 一键清空事件
     *
     * @param dto 项目参数
     * @return 操作结果
     */
    @PostMapping("/clearEvent")
    public AjaxResult<?> clearEvent(@RequestBody ProjectDelOrQueryDTO dto) {
        dispatchCoreService.clearEvent(dto.getProjectId());
        return AjaxResult.success();
    }

    /**
     * 霸屏操作
     *
     * @param dto 事件参数
     * @return 操作结果
     */
    @PostMapping("/screenDominance")
    public AjaxResult<?> screenDominance(@RequestBody DispatchEventDelDTO dto) {
        dispatchCoreService.screenDominance(dto);
        return AjaxResult.success();
    }

    /**
     * 取消霸屏
     *
     * @param dto 事件参数
     * @return 操作结果
     */
    @PostMapping("/clearScreenDominance")
    public AjaxResult<?> cancelScreenDominance(@RequestBody DispatchEventDelDTO dto) {
        dispatchCoreService.cancelScreenDominance(dto);
        return AjaxResult.success();
    }

    /**
     * 校验标签设备
     *
     * @param dto 标签设备校验参数
     * @return 校验结果（true=通过）
     */
    @PostMapping("/checkLabelDevice")
    public AjaxResult<?> checkLabelDevice(@RequestBody DispatchCheckLabelDTO dto) {
        boolean matched = dispatchCoreService.checkLabelDevice(dto);
        if (!matched) {
            return AjaxResult.success(I18nUtils.getMessage("dispatch.project.label.device.not.matched"), false);
        }
        return AjaxResult.success(true);
    }

    /**
     * 人工调度禁用设备（批量）。
     * <p>
     * 标记设备为调度禁用，调度中心筛选设备时默认排除该设备。
     * 立即设置 accountStatus=DISABLED + Redis Set 标记人工禁用来源；
     * 在途任务不主动取消（自然完成），新任务不再分配。
     */
    @PostMapping("/device/disable")
    public AjaxResult<DeviceDisableResult> disableDevice(@RequestBody DeviceDisableDTO dto) {
        String operator = SecurityUtils.getUserId() != null ? SecurityUtils.getUserId().toString() : null;
        DeviceDisableResult result = devicePoolCommandService.manualDisable(dto, operator);
        return AjaxResult.success(result);
    }

    /**
     * 取消调度禁用设备（批量）。
     * <p>
     * 仅取消"人工禁用"的设备，恢复 accountStatus=IDLE。
     * 风控禁用和设备物理锁定不受影响。
     */
    @PostMapping("/device/enable")
    public AjaxResult<DeviceDisableResult> enableDevice(@RequestBody DeviceDisableDTO dto) {
        String operator = SecurityUtils.getUserId() != null ? SecurityUtils.getUserId().toString() : null;
        DeviceDisableResult result = devicePoolCommandService.manualEnable(dto, operator);
        return AjaxResult.success(result);
    }

    /**
     * 项目生命周期类操作（暂停 / 终止）后调用：推送 DevicePool + JobTask WS，
     * 让前端的"设备池状态"和"任务列表"立刻刷新到最新（设备 IDLE、任务 CANCEL）。
     * <p>
     * 复用 ProjectLifecycleListener.FINISHED 分支的广播策略；FINISHED 走的是异步段触发，
     * 这里 pauseProject/terminate 是同步段触发，调用方不同，广播必须显式触发一次。
     */
    private void pushAfterProjectLifecycle(String projectId) {
        if (projectId == null) {
            return;
        }
        try {
            devicePoolWebSocketHandler.broadcastByProjectId(projectId, null);
            jobTaskWebSocketHandler.broadcastByProjectId(projectId);
        } catch (Exception ex) {
            log.warn("项目操作后推送WS异常, projectId={}", projectId, ex);
        }
    }

    /**
     * 查询设备池标签
     *
     * @param dto 项目参数
     * @return 设备池标签列表
     */
    @PostMapping("/queryDevicePoolLabel")
    public AjaxResult<List<DevicePoolLabelVO>> queryDevicePoolLabel(@RequestBody ProjectDelOrQueryDTO dto) {
        List<DevicePoolLabelVO> list = dispatchCoreService.queryDevicePoolLabel(dto);
        return AjaxResult.success(list);
    }

    /**
     * 项目执行简报导出（5-sheet xlsx）。
     * <p>
     * 模板结构参考 {@code XXX项目简报_20280807.xlsx}：
     * <ol>
     *     <li>项目总览（KV：项目名/业务/平台/链接/服务时间/执行时长/设备/账号/地区/进场模式/互动数/话题数/评论数/线索数）</li>
     *     <li>矩阵在线时长（按账号入场/退场 + 在线时长）</li>
     *     <li>矩阵评论明细（评论派单记录 — {@code social_dispatch_comment_record}）</li>
     *     <li>线索-直播观众（Redis Set channel=online_user 按 unique_id 聚合查询次数）</li>
     *     <li>线索-互动观众（Redis Set channel=live_comment）</li>
     * </ol>
     * 异常时直接抛出由全局异常处理接管，避免写出半成品 xlsx。
     * <p>
     * 文件名："{项目名称}_项目简报_YYYYMMDD.xlsx"；项目名为空时 fallback 到"未命名项目"。
     */
    @PostMapping("/exportBriefing")
    public void exportBriefing(@RequestBody ProjectBriefingExportDTO dto,
                               HttpServletResponse response) throws IOException {
        String projectName = resolveProjectName(dto.getProjectId());
        String filename = projectName + "_项目简报_" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        ExcelContextUtil.setDownloadHeader(response, filename);
        byte[] xlsx = projectBriefingExportService.export(dto.getProjectId());
        response.getOutputStream().write(xlsx);
        response.getOutputStream().flush();
    }

    /**
     * 项目截图记录导出（zip 包，按 {@code 项目名/设备IP/任务名/logId_序号_原文件名} 目录组织）。
     * <p>
     * 数据流：social_dispatch_project → social_system_task（projectId 过滤）→
     * social_system_task_log（ai_log/ai_photos 非空）→ ai_photos（即 taskPics）每张图
     * 从 MinIO 拉原图字节流后打包进 ZIP；不再生成 Excel。
     * <p>
     * 拉取失败 / 空 fileKey 的图直接跳过；存在任意失败时 ZIP 根目录额外写一份
     * {@code _MANIFEST.txt} 汇总失败清单，便于后续追溯或重试。
     * <p>
     * 响应头：{@code Content-Type=application/zip} + {@code Content-Disposition} 携带
     * URL 编码后的中文文件名（避免 ExcelContextUtil 自动追加 {@code .xlsx} 后缀）。
     */
    @PostMapping("/exportScreenshot")
    public void exportScreenshot(@RequestBody ProjectScreenshotExportDTO dto,
                                 HttpServletResponse response) throws IOException {
        String projectName = resolveProjectName(dto.getProjectId());
        String filename = projectName + "_截图记录_" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + ".zip";
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/zip;charset=UTF-8");
        response.setHeader("Content-Disposition",
                "attachment;filename=" + URLEncoder.encode(filename, StandardCharsets.UTF_8.name()));
        byte[] zipBytes = projectScreenshotExportService.exportZip(dto.getProjectId());
        response.getOutputStream().write(zipBytes);
        response.getOutputStream().flush();
    }

    /**
     * 查项目名（用于"简报/截图记录"导出文件名）。
     * <p>
     * 失败兜底返回"未命名项目"，避免文件名出现空段。
     */
    private String resolveProjectName(Long projectId) {
        if (projectId == null) {
            return "未命名项目";
        }
        try {
            ProjectPageVO detail = dispatchCoreService.detail(String.valueOf(projectId));
            if (detail != null && cn.hutool.core.util.StrUtil.isNotBlank(detail.getProjectName())) {
                return detail.getProjectName();
            }
        } catch (Exception ex) {
            log.warn("查询项目名称失败, projectId={}: {}", projectId, ex.getMessage());
        }
        return "未命名项目";
    }
}
