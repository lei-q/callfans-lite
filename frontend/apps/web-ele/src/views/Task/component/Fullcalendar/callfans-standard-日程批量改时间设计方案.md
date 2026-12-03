# 日程任务块批量时间调整设计方案

> **版本**：v0.9.2 · 2026-09-10
> **需求编号**：REQ-2609-113
> **需求来源**：日程管理 — 设置失败或希望做时间调整时，期望能够选择多个任务块，进行拖动或删除，能够批量修改执行时间。
> **设计原则**：
> 1. 最大化复用——单条编辑链路（冲突检测 / cron 重算 / XXL-Job 重建）已稳定，批量接口编排复用；
> 2. 部分成功——涉及 XXL-Job 远程调用，不用大事务，单条失败不阻断其他任务块；
> 3. 拖动即平移——保持任务块之间的相对时间间隔，只做整体偏移；
> 4. 顺手修债——现有单条编辑路径遗漏 Redis 延迟任务取消事件，本次一并修复。

---

## 0. 实施进度追踪

| 阶段 | 状态 | 说明 |
|---|---|---|
| 方案设计 | ✅ 本文档 | 2026-09-10 |
| 后端 DTO/VO 新增 | ⏳ 待开发 | ScheduleBatchUpdateTimeDTO + 结果 VO |
| 后端批量改时间接口 | ⏳ 待开发 | `POST /social/system-schedule/batch/update-time` |
| 编辑路径延迟任务取消修复 | ⏳ 待开发 | 编辑日程补发 ScheduleDelayCancelEvent("UPDATE") |
| 批量删除对接 | ✅ 后端已具备 | `DELETE /social/system-schedule/del` 已支持 scheduleIds 列表 |
| 前端多选/拖拽（独立前端仓库） | ⏳ 待联调 | 本文档仅定义接口契约 |
| 测试验证 | ⏳ 待做 | — |

> **文档维护约定**：此后每次需求设计、开发、维护都要更新本 md 文档的「实施进度追踪」与对应章节。

---

## 1. 需求理解

| 场景 | 用户动作 | 系统行为 |
|---|---|---|
| 设置失败/计划调整 | 在日程视图框选/点选多个任务块 | 任务块进入多选状态 |
| 拖动调整 | 按住选中块整体拖到新时间位置 | 所有选中块**保持相对间隔整体平移**，重算调度时间 |
| 删除 | 多选后点删除/按 Delete | 批量删除（后端能力已具备） |
| 批量改时间 | 多选后右键/工具栏"修改时间"，指定新时间 | 按规则批量更新执行时间 |

**关键语义**：
- **拖动 = SHIFT 平移**：每个任务块的新时间 = 原时间 + 统一偏移量（分钟，可正可负），保持块间相对间隔；
- **批量改时间 = SET 设定**：将选中块统一设到指定时间（同账号多块必然冲突，逐条校验跳过）；
- **删除**：复用现有批量删除接口，零后端改动。

---

## 2. 现状分析（源码实证）

### 2.1 数据模型（已具备，无需改表）

[SystemTaskSchedule.java](file:///d:/workspace-open/callfans-standard/social/api/src/main/java/cn/callfans/social/api/config/api/entities/SystemTaskSchedule.java)（表 `social_system_task_schedule`）核心字段：

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | Long | 日程主键（雪花 ID） |
| `executionTime` | LocalDateTime | **执行时间（拖动修改的核心字段）** |
| `endTime` | LocalDateTime | 重复日程截止时间（SINGLE 类型为 null） |
| `nextTime` | LocalDateTime | 下次执行时间 |
| `cronExpr` | String | cron 表达式（XXL-Job 调度依据） |
| `scheduleType` | String | SINGLE 单次 / DAY 天 / WEEK 周 / MIN 分钟 |
| `repeatInterval` | Integer | 重复间隔 |
| `durationTime` | Integer | 持续时间（默认 10 分钟） |
| `delayTimeRange` | Integer | 延后随机区间（分钟），>0 时入 Redis ZSet 延迟队列 |
| `jobId` | Integer | XXL-Job 任务编号 |
| `accountId` | Long | 账号（冲突检测维度） |
| `isActive` | Integer | 1 不可用（时间已过）/ 0 可用 |

### 2.2 现有接口盘点

| 接口 | 能力 | 与本需求关系 |
|---|---|---|
| `POST /social/system-schedule/update` | 单条编辑日程 | 批量接口编排复用其内部逻辑 |
| `DELETE /social/system-schedule/del` | **批量删除**（List\<scheduleId\>） | ✅ **删除场景后端零改动**，前端多选直接对接 |
| `POST /batch/operate` | 按账号批量**生成**日程 | 是"新建"语义，不含已有 scheduleId，不适用 |
| `POST /acc/schedule` | 查账号下日程 | 前端渲染任务块的数据源 |

### 2.3 单条编辑链路（批量改时间的复用基准）

[SystemTaskScheduleRepositoryImpl.java#L453-L535](file:///d:/workspace-open/callfans-standard/social/server/src/main/java/cn/callfans/social/api/config/server/repository/impl/SystemTaskScheduleRepositoryImpl.java#L453-L535) 编辑分支：

```
1. 执行中/排队中校验（SystemTask IN_EXECUTION/IN_QUEUE → 拒绝）
2. conflict(accountId, dto) 时间冲突检测（同账号时间窗重叠校验）
3. 查原日程 scheduleMapper.selectById(scheduleId)
4. 重算 cron：CronUtils.toCronExpression(executionTime, scheduleType, repeatInterval, durationTime, delayMinutes)
   - SINGLE：endTime/nextTime 置 null
   - delayTimeRange>0：重新随机 [1, delayTimeRange] 分钟
5. XXL-Job：stop(jobId) → update(scheduleConf=cronExpr) → start(jobId)
   - 新时间已过：不 start，isActive=1
6. saveOrUpdateBatch 落库
```

### 2.4 批量删除链路（已具备完整副作用处理）

[SystemTaskScheduleRepositoryImpl.java#L249-L282](file:///d:/workspace-open/callfans-standard/social/server/src/main/java/cn/callfans/social/api/config/server/repository/impl/SystemTaskScheduleRepositoryImpl.java#L249-L282)：

```
1. 执行中/排队中校验 → 整批拒绝
2. ScheduleDelayCancelEvent(scheduleId, "DELETE")  ← 取消 Redis ZSet 延迟项
3. XXL-Job stop + remove
4. 删 DB + 删 plan:schedule:task:template:{id} Redis 模板
5. 删关联 SystemTask + SystemPlanRel
```

### 2.5 发现的存量缺陷（本次顺带修复）

❌ **编辑日程时未取消旧延迟任务**：编辑路径（L453-L535）没有发布 `ScheduleDelayCancelEvent`，
而删除路径（L264）和暂存路径（L992）都有。当 `delayTimeRange>0` 的日程修改时间后，
Redis ZSet（`task:delay:queue`）中尚未触发的旧延迟项不会被移除，**任务会在旧时间点误触发**。
批量改时间时必须在时间更新前补发 `ScheduleDelayCancelEvent(scheduleId, "UPDATE")`。

---

## 3. 方案设计

### 3.1 整体架构

```
前端日程视图（独立前端仓库）
  │ 多选任务块（框选/Shift+点选）
  ├── 拖拽 ──► 计算 deltaMinutes ──► POST /batch/update-time {mode:SHIFT, deltaMinutes}
  ├── 删除 ──► DELETE /del {scheduleIds:[...]}           【后端已具备】
  └── 改时间 ─► 指定 targetTime ──► POST /batch/update-time {mode:SET, targetExecutionTime}
                                          │
                                          ▼
                        SystemScheduleController.batchUpdateTime
                                          │
                                          ▼
                    SystemTaskScheduleAdminService.batchUpdateExecutionTime
                                          │
              ┌───────────────────────────┼───────────────────────────┐
              ▼                           ▼                           ▼
        1. 批量查日程               2. 逐条处理（无大事务）        3. 汇总结果
        执行中/排队中 → failure      计算新时间 → 冲突预检
                                     → 取消旧延迟项 → 重算 cron
                                     → XXL-Job 重建 → 落库
```

### 3.2 两种修改模式

| 模式 | 字段 | 时间计算规则 | 适用场景 |
|---|---|---|---|
| `SHIFT` 平移 | `deltaMinutes`（Long，正=延后/负=提前） | newExecution = oldExecution + Δ；newEnd = oldEnd + Δ | **拖拽**，保持相对间隔 |
| `SET` 设定 | `targetExecutionTime`（LocalDateTime） | newExecution = target；newEnd = target + (oldEnd - oldExecution)（保持持续时长） | 统一改点，同账号多块冲突时逐条跳过 |

### 3.3 核心流程（逐条处理，部分成功）

```
batchUpdateExecutionTime(dto)
  │
  ├─ 1. 参数校验：scheduleIds 非空、mode 与对应字段合法、批量上限 200 条
  ├─ 2. 一次 IN 查询全部日程（避免循环查库）
  │     不存在的 scheduleId → failures(NOT_FOUND)
  ├─ 3. 执行中/排队中预检：批量 count SystemTask
  │     IN_EXECUTION/IN_QUEUE 命中的日程 → failures(IN_EXECUTION)，不参与后续
  ├─ 4. 计算每条新时间（SHIFT/SET），SINGLE 仅改 executionTime
  │     新时间早于当前时间 → failures(TIME_PAST)
  ├─ 5. 批量内部冲突预检（内存）：
  │     同账号 + 时间窗重叠（durationTime）的"选中块之间"→ 后一条 failures(INNER_CONFLICT)
  ├─ 6. 逐条处理（try-catch 隔离，单条失败记入 failures）：
  │     a. conflict() 与库内其他日程冲突检测
  │     b. publishEvent(ScheduleDelayCancelEvent(scheduleId, "UPDATE"))  ← 取消旧延迟项
  │     c. delayTimeRange>0 重新随机 delayMinutes（与单条编辑行为一致）
  │     d. CronUtils.toCronExpression 重算 cron
  │     e. XXL-Job stop → update(scheduleConf) → start（时间已过则 isActive=1 不 start）
  │     f. UPDATE social_system_task_schedule
  │           SET execution_time/end_time/next_time/cron_expr/is_active
  └─ 7. 返回 {total, successCount, failures:[{scheduleId, code, message}]}
```

### 3.4 为什么不用大事务

| 因素 | 说明 |
|---|---|
| XXL-Job 是远程 HTTP 调用 | 大事务内发远程调用 = 长事务 + 连接占用，网络抖动放大故障 |
| 单条冲突/失败不应回滚全部 | 200 条里 3 条冲突，其余 197 条应成功 |
| 与现有代码风格一致 | saveBatchSchedule / batchOperateSchedules 均为逐条处理风格 |

**一致性兜底**：DB 更新成功但 XXL-Job 调用失败时，日志 error + failures 记录；
现有 XXL-Job 扫描/人工重试机制可恢复；下一轮编辑该日程时仍会 stop/update 幂等修复。

---

## 4. 接口设计

### 4.1 批量修改执行时间（新增）

**请求**：`POST /social/system-schedule/batch/update-time`

```json
// SHIFT 平移模式（拖拽）
{
  "scheduleIds": ["1900000000000001", "1900000000000002"],
  "mode": "SHIFT",
  "deltaMinutes": 45
}

// SET 设定模式（批量改点）
{
  "scheduleIds": ["1900000000000001"],
  "mode": "SET",
  "targetExecutionTime": "2026-09-11 10:00:00"
}
```

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| scheduleIds | List\<String\> | 是 | 日程 ID 列表，上限 200 |
| mode | String | 是 | `SHIFT` 平移 / `SET` 设定 |
| deltaMinutes | Long | SHIFT 必填 | 偏移分钟数，负=提前 |
| targetExecutionTime | String(yyyy-MM-dd HH:mm:ss) | SET 必填 | 目标执行时间 |

**响应**：

```json
{
  "code": 200,
  "data": {
    "total": 5,
    "successCount": 3,
    "failures": [
      {"scheduleId": "1900000000000003", "code": "IN_EXECUTION", "message": "执行中的日程不能被修改"},
      {"scheduleId": "1900000000000004", "code": "CONFLICT", "message": "与账号 1024 在该时间段的其他日程冲突"}
    ]
  }
}
```

**失败码枚举**：

| code | 含义 |
|---|---|
| NOT_FOUND | 日程不存在或已被删除 |
| IN_EXECUTION | 存在执行中/排队中任务，不可改 |
| TIME_PAST | 新执行时间早于当前时间 |
| INNER_CONFLICT | 与本次选中的其他任务块冲突 |
| CONFLICT | 与账号下已有日程冲突 |
| JOB_UPDATE_FAILED | 调度器更新失败（DB 已更新，需人工关注） |

### 4.2 批量删除（已具备，前端直接对接）

**请求**：`DELETE /social/system-schedule/del`

```json
{ "scheduleIds": ["1900000000000001", "1900000000000002"] }
```

⚠️ **现有语义注意**：删除链路是"**任一**日程执行中 → **整批抛 BusinessException 拒绝**"。
前端需捕获该错误并提示"选中的任务块中包含执行中的日程，请取消选择后重试"。
本期不改删除语义（避免影响其他调用方）。

---

## 5. 改动清单

### 5.1 新增文件（3 个）

| 文件 | 路径 | 说明 |
|---|---|---|
| `ScheduleBatchUpdateTimeDTO.java` | social/api/.../dto/sechedule/ | 批量改时间请求 DTO |
| `ScheduleBatchUpdateTimeVO.java` | social/api/.../vo/schedule/ | 批量结果 VO（含 failures 内部类） |
| 无新增 Service 类 | — | 方法挂到现有 `SystemTaskScheduleAdminService` |

### 5.2 改动文件（4 个）

| 文件 | 改动 |
|---|---|
| `SystemScheduleController.java` | 新增 `POST /batch/update-time` 接口 |
| `SystemTaskScheduleAdminService(Impl).java` | 新增 `batchUpdateExecutionTime` 方法：批量查询/预检/逐条编排/结果汇总 |
| `SystemTaskScheduleRepository(Impl).java` | 新增 `shiftSingleScheduleTime` 单条时间更新原子方法（cron 重算+延迟取消+XXL-Job 重建），供批量循环调用 |
| `SystemTaskScheduleRepositoryImpl.java` | **修复存量缺陷**：编辑路径 L453 分支补发 `ScheduleDelayCancelEvent(scheduleId, "UPDATE")` |

### 5.3 零改动

| 文件/模块 | 说明 |
|---|---|
| SystemTaskSchedule 实体 / 数据库表 | 无 DDL |
| `/del` 批量删除接口 | 已具备完整能力 |
| `CronUtils` / XXL-Job 客户端 / 冲突检测 | 直接复用 |

### 5.4 前端（独立仓库，本期只定契约）

| 功能点 | 实现要求 |
|---|---|
| 多选 | 单击选中、Ctrl/Shift 多选、空白处拖拽框选；选中态高亮 |
| 拖拽平移 | 按时间轴网格吸附（建议 15 分钟粒度），实时浮层显示"移动到 xx:xx"；松手时取**最早块与光标初始位置的偏移量**作为统一 deltaMinutes，保证块间间隔不变 |
| 批量删除 | 选中后工具栏删除按钮/Delete 键 → 调 `DELETE /del` |
| 批量改时间 | 右键菜单"修改执行时间" → 时间选择器 → SET 模式 |
| 结果反馈 | 根据 successCount/failures toast 汇总："成功 3 个，失败 2 个"，失败项展示原因 |

---

## 6. 关键逻辑细节

### 6.1 重复日程（DAY/WEEK/MIN）的时间平移

- `executionTime`：加 Δ（cron 的时分秒/首次基准）；
- `endTime`：同步加 Δ（保持持续周期不变）；
- `repeatInterval` / `durationTime`：**不动**；
- `cronExpr`：用新 executionTime + 原 scheduleType/repeatInterval/durationTime 重新生成；
- SET 模式下 endTime = target + (oldEnd − oldExecution)，保持持续时长。

### 6.2 冲突检测复用

[SystemTaskScheduleRepositoryImpl.java#L776](file:///d:/workspace-open/callfans-standard/social/server/src/main/java/cn/callfans/social/api/config/server/repository/impl/SystemTaskScheduleRepositoryImpl.java#L776)
`conflict(accountId, dto)` 为 private，且入参是 ScheduleUpdDTO。批量实现中：
- 将可见性提升为包级/public 或抽公共方法 `checkConflict(accountId, scheduleId, executionTime, endTime, durationTime)`；
- 查询条件已用 `.ne(id, scheduleId)` 排除自身，批量调用天然安全；
- 批量内部冲突先在内存预检（选中块两两比对），减少远程无谓调用。

### 6.3 delayTimeRange 处理

- 平移/设定后重新随机延迟分钟数（与现有编辑路径行为一致：每次更新都重随机）；
- 旧延迟项必须先发 `ScheduleDelayCancelEvent("UPDATE")` 清除，再由下一次触发链路重新入队。

### 6.4 时间已过的处理

与单条编辑一致（[L509-L515](file:///d:/workspace-open/callfans-standard/social/server/src/main/java/cn/callfans/social/api/config/server/repository/impl/SystemTaskScheduleRepositoryImpl.java#L509-L515)）：
- 新时间 > now：stop → update cron → start；
- 新时间 ≤ now：不 start，`isActive=1`。

> 决策：批量 SHIFT 向前拖到已过时间是否拦截？见决策点 2。

---

## 7. 决策点（待确认）

| # | 决策点 | 推荐方案 |
|---|---|---|
| 1 | 部分失败策略 | **部分成功 + failures 明细**（不用大事务、不整批回滚） |
| 2 | 新时间早于当前时间 | SHIFT 场景允许落入过去（isActive=1 不启动，与现有编辑一致），还是直接 TIME_PAST 拦截？**推荐拦截**，拖动场景落到过去基本是误操作 |
| 3 | 批量上限 | 单次 ≤ 200 条（控制 XXL-Job 调用次数与接口耗时） |
| 4 | SET 模式同账号多块 | 逐条冲突校验，冲突项 CONFLICT 失败，不自动顺延 |
| 5 | 存量缺陷修复范围 | 顺带修复编辑路径遗漏 ScheduleDelayCancelEvent（低风险、与本需求强相关） |
| 6 | 删除语义是否调整 | 本期不动（整批拒绝），仅前端做选中预检提示 |

---

## 8. 风险与回滚

| 风险 | 概率 | 影响 | 缓解 |
|---|---|---|---|
| 循环调 XXL-Job 耗时较长（200 条 × 3 次远程调用） | 中 | 接口超时 | 上限 200；日志打印进度；必要时下期改异步任务+进度查询 |
| 批量内部冲突漏判导致同账号重叠 | 低 | 任务同时刻抢占设备 | 内存预检 + DB conflict 双重校验 |
| delayTimeRange 旧延迟项残留误触发 | 中 | 旧时间点执行任务 | 补发 ScheduleDelayCancelEvent（同时修复存量缺陷） |
| DB 更新成功但 XXL-Job 失败 | 低 | 到点不触发 | failures 返回 JOB_UPDATE_FAILED；编辑接口可幂等修复 |
| 重复日程 cron 重算与预期不符 | 低 | 触发节奏变化 | 复用 CronUtils 原参数，仅换时间基准；单元测试覆盖 4 种 scheduleType |

**回滚方案**：
- 新增接口独立，下线接口即可回滚，不影响现有单条编辑/删除；
- 存量缺陷修复（补事件发布）如引发异常，单独 revert 该一行事件发布；
- 无 DDL，无数据迁移。

---

## 9. 阿里巴巴规范对齐点

| 规范条目 | 落地位置 |
|---|---|
| 单一职责 | Controller 只收参；AdminService 负责编排；Repository 原子方法负责单条调度链 |
| 魔法值 | mode/失败码使用枚举（`BatchTimeModeEnum`、`ScheduleBatchFailCode`） |
| 参数校验 | `@Validated` + scheduleIds 非空/上限 200/mode 与字段互斥校验 |
| 异常处理 | 逐条 try-catch，catch 必须有 error 日志 + scheduleId 上下文 |
| 事务边界 | 不包裹远程调用；单条 DB 更新独立短事务 |
| 循环优化 | 日程查询、执行中校验用 IN 批量查询，禁止循环内查库 |
| 命名 | batchUpdateExecutionTime / shiftSingleScheduleTime / ScheduleBatchUpdateTimeDTO |
| 日志 | info 记录入参摘要与成功数，warn 记录冲突跳过，error 记录调度器失败 |

---

## 10. 后续演进方向

| 阶段 | 内容 |
|---|---|
| v1.0 | 拖拽辅助线/碰撞提示；批量改时间支持"顺延 N 天"快捷操作 |
| v1.1 | 大批量（>200）异步化：提交任务 + WS 推送进度 |
| v1.2 | 批量操作审计日志（谁在何时平移了哪些任务块，偏移多少） |
| v1.3 | 周/月视图跨天拖拽、重复日程"仅改本次/改此后全部"选择 |
