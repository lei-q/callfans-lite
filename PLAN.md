# CallFans Lite · 开发计划（PLAN）

> 本文档是后续开发的唯一入口。界面设计见 [design/界面设计.md](design/界面设计.md)（**2026-11-26 依据现有两个前端重做；旧 `DESIGN.md` 与原型已整体废弃**，移入 `design/_废弃/`）。
> 状态：设计已重做、旧原型废弃，进入工程化；**首版范围已定稿（2026-11-26）**，见 §1 决定 9、10。**以下所有「现状」都来自对三个代码库的真实阅读，标注了依据；标注「未验证」的是我没有读到或没有运行过的部分。**

---

## 0. 一句话目标

把 CallFans（云机 / RPA 管理平台）做成**一个安装即用的桌面应用**（Windows exe / macOS dmg）：默认零中间件（本地缓存 + SQLite + 本地磁盘 + 本地定时），可在设置里切换回 Redis / MySQL / MinIO / XXL-JOB；前端重做为一套自有的毛玻璃设计系统，保留全部业务功能，交互更简单。

## 1. 已确认的决定（来自与产品方的对话，不再讨论）

| # | 决定 |
|---|---|
| 1 | 外壳用 **Electron**（不是 Tauri） |
| 2 | 范围：**单机单用户为主**，企业能力放进「管理」菜单，仅**超级管理员**可见 |
| 3 | RPA 服务**整体废弃**：Java 里所有调用 RPA 的代码剔除；**排队、准入、超时、终态复用 Java 现有链路，只新增本地执行器**（§4.2）；脚本运行在 `sma-autoui` 之上，该库由你们维护、需同步改造 |
| 4 | 设备连接：USB 真机、局域网 adb、云机（WebRTC / vmaos）**统一展示为「设备」，不区分来源** |
| 5 | 投屏第一版：**adb 截图轮询**（约 5–9 帧/秒）；后续换 scrcpy |
| 6 | 视觉：**第一版毛玻璃（已定稿，不再改方向）**：浮动圆角侧栏 + 主面板、苹果蓝 `#0a84ff`、壁纸渐变上的半透明玻璃；深色默认，浅色可选；组件的**结构、尺寸、命名**按 **Ant Design** 体系 |
| 7 | 新建**独立工程 `callfans-lite`**：后端从 `callfans-standard` 的 `test` 分支**复制**进来，脚本与前端整合进来；**原工程（standard / socialmedia / platform）一律不改、不污染** |
| 8 | 来源基准：Java = `callfans-standard` 的 `test`（复制进新工程）；RPA 控制面（仅阅读）= `dev/云机隧道-lja`；**脚本源码与运行库 = `sma_autoui` 的 `master`（1.3.2）**；前端 = `test` |
| 9 | **首版范围外（已决，不做）**：`RPA_MOBILE` 流程；数据中心统计（TDengine 不进 Lite）；历史任务 / 日志 / 素材导入（只导入账号、设备、应用管理、脚本、日程等配置类数据）。**首版范围内**：**USB 真机接入（必做，任务 3.19）** |
| 10 | **设备范围 = 方案 B「只带设备使用面」**（决定 4 里的「云机全套」按此理解）：带 CLOUD_PHONE（隧道、代理、安装、截屏、shell…）、AIBOX_L02（槽位、开机、新机）、局域网真机、USB 真机；**不带** ARM 服务器 / 节点 / 容器 / 镜像 / 磁盘 / BMC / Harbor / DHCP 基础设施管理（留给高性能模式）；详见 §4.2.19 |

## 2. 现状盘点（真实读到的）

### 2.1 Java 后端（callfans-standard，`origin/test`）
- Spring Boot **3.5.9** / **JDK 17** / Maven 多模块；单体 `admin` 聚合 sso / mobile / social / ingest。
- **Redis**：约 101 个文件、约 530 处 `redisTemplate`；Redisson 分布式锁约 18 处；pub/sub 用于 WebSocket 扇出；**4 处 Lua**（`TokenBucketLimiter`、`CacheService`、`TaskTimeoutGuardService`）。
- **MySQL**：MyBatis-Plus 3.5.5；100 个 Mapper XML；三个 schema（`callfans-standard` / `gy_gateway` / `callfans_rx`），存在跨库 join（`gy_gateway.sys_user`）；MySQL 专有 SQL 约 10–15 处（`ON DUPLICATE KEY`、`JSON_EXTRACT`、`FIND_IN_SET`、`DATE_FORMAT`、`GROUP_CONCAT`，`CONCAT(` 119 处）；DDL 84 张表，`deploy/mysql/init/01_schema.sql`。
- **MinIO**：全部经内部闭源库 `com.gy.oss.OssUtil`，约 14 个调用文件；`CloudTenantFileUploader` 直接用 MinIO SDK（面向云机厂商桶，**不替换**）。
- **XXL-JOB**：约 15 个 `@XxlJob` 处理器 + 67 处 `@Scheduled/@Async`；**cron 配置在调度中心的库里，不在仓库**，需要从现网导出。
- **第五个外部依赖**：TDengine（`callfans.tdengine.url`，数据中心统计）。**Lite 不带、不做统计（决定 9）。**
- pom 中声明但**未使用**：RocketMQ、Dubbo、Nacos client、SkyWalking（可清理）。

### 2.2 RPA（callfans-rpa，读取分支 `dev/云机隧道-lja`；**将整体废弃，见 §4.2**）
- **仓库只有控制面**：Django 4.2 + DRF + Celery（3 个队列）+ Channels + Redis + MySQL + RabbitMQ + MinIO；Docker 部署。
- **脚本源码在 `sma_autoui` 仓库的 `script/`**（不含 test 共 77 个、15 个平台），运行在公网 PyPI 包 `sma-autoui`（2 万行框架）之上；`rpa_process` 表里是副本，Java 引用的是表里的 UUID（详见 §4.2.1、§4.2.10）。
- 栈：Python 3.12、Appium 3.8.0 + `uiautomator2@8.7.0` driver、Appium-Python-Client 6.0.5；脚本入参协议 `-u -d -a -p -ver -key value`。
- 设备模型：`Board`（`adb_port`、`appium_port`、`max_phones`、`max_concurrency`）+ `Phone`；adb 连接重试 0/10/20/30/60/90s。
- 日志：Redis APPEND → 任务结束拷进 MySQL `TaskLog`（worker 崩溃会丢）；无结构化日志。
- 死代码：Ansible 遗留（`InventoryMixin` 等）、RabbitMQ robot、pyinstaller 遗留。

### 2.3 前端（cloud_phone_web，`origin/test`）
- Vue 2 + ant-design-vue **1.7.8**（vue-cli）；`@yume-chan/*`（浏览器 adb/scrcpy，经服务端 wss 代理）；`@vmaos/webrtc-sdk` 0.3.2；jsPlumb 流程编辑器；vue-i18n 5 语种（zh-CN / en-US / zh-TW / th-TH / vi-VN）。
- 接口前缀：`/mcc/api/*`（设备、ARM、节点、镜像、应用）、`/rpa/api/*`（流程、作业）、`/social/*`（账号、计划、任务、代理、分组）、`/auth/*`、`/dashboards/*`。
- 主色 `#176ac5`，无 CSS 变量体系；无深色模式。

## 3. 业务规则（以 Java 为准，前端必须遵守）

> 以下来自对 `origin/test` 的只读核对，每条给出依据；**未验证**表示该规则只读了入口、没读到 Service 末端。

### 3.1 账号 ↔ 设备 ↔ 代理 的关系

```
SysUser 1──* DeviceOrg *──1 MobileDevice        用户拥有设备；超级管理员看全部
MobileDevice 1──* Account                       Account.deviceId；一台设备可有多个账号，但每个应用最多 1 个
MobileDevice *──1 MobileNetwork (代理)           关联表 social_mobile_network_association；一台设备最多 1 个代理
MobileNetwork 1──* MobileDevice                 一个代理最多服务 4 台设备（上限只在 /account/check 里校验）
MobileSuite 1──* MobileSuiteOrg *──1 MobileDevice   设备分组；一台设备可在多个分组
Account → 设备 → 代理                            账号没有直接的代理，其有效代理 = 所在设备的代理
```

依据：`AccountController` `PUT /account/bind`、`POST /account/check`；`MobileNetworkController` `PUT /bind`；`AccountAdminServiceImpl`。

### 3.2 绑定前必须预检（对应 `POST /account/check`，UI 要在提交前自己先算一遍）

| 规则 | 级别 | 说明 |
|---|---|---|
| 应用地区（国内/国外）≠ 设备地区 | **阻止** | `ApplicationManagement.appArea` vs 设备 `armArea` |
| 设备离线 | 阻止（账号）/ 提醒（代理） | 代理会在设备上线后自动下发 |
| 设备上已有同应用账号 | 提醒 | 会被替换（需传 `orgId`）；旧账号被解绑 |
| 账号已绑在别的设备 | 提醒 | 迁移；旧设备 `isBindAccount` 置 `UNBINDING` |
| 同应用的账号分散在不同设备（批量时） | 阻止 | `account.check.same.app.device` |
| 代理 `ARREARAGE`（欠费）/ `INVALID`（失效）/ `LEISURE`（未启用） | 阻止 | `networkStatus` |
| 代理已过期 | 阻止 | `expirationTime` |
| 代理地区与设备地区不一致 | 阻止 | 国内设备只能用国内代理，反之亦然 |
| 代理已绑满 4 台 | 阻止 | 只在 `/account/check` 校验，`bindNetwork` 本身不拦 |

### 3.3 绑定的副作用（后端已实现，UI 要在确认框里提示）
- **绑定账号**：写入 `Account.deviceId/deviceIp/deviceIdx/devicePort/deviceAliases/nodeId/armId`；改写 `SystemPlanRel.targetValue`；发布 `DeviceAccountBoundEvent`（创建重启任务）；设备 `isBindAccount=BINDING`。**不会**动代理、**不会**触发登录。
- **解绑账号**：设备字段全置 `-`，`loginStatus` 重置为 `NOT_LOGIN`；从进行中的调度项目设备池移除；发布 `DeviceAccountUnboundEvent` 与 `AccountCollectionSwitchEvent(false)`。
- **绑定代理**：先删该设备旧关联再插入；非 `ARREARAGE` 时 `networkStatus=BINDING`；离线设备存「待下发」任务（`tryProvisionPendingProxy`）。

### 3.4 权限
- **超级管理员 = `SysUser.isAdmin()`，即 `userId == 1`**；其角色得到权限 `*:*:*`。普通用户通过菜单权限串（`@ss.hasPermi`）+ 数据范围（`DataScopeAspect`，当前只启用 `1=全部` 与 `5=仅本人`）。
- **设备可见性**：非超级管理员只看 `DeviceOrg` 里分配给自己的设备；超级管理员 `isShowAll`。
- 仅超级管理员的能力：**编辑系统分组（`PRODUCT` 类型）**、看全部设备 / 分组 / 账号、角色列表里看到管理员角色、ARM 服务器与节点、镜像、磁盘挂载、用户与角色、租户。
- **注意**：`ArmNodeController`、`ImageController` 在已读文件里**没有 `@PreAuthorize`**，只靠菜单权限控制 → 轻量版必须在**接口层补权限校验**，不能只靠隐藏菜单（见 §9 风险）。

### 3.5 Java 已有 vs 需要新增
- **已有**：多账号→一设备、多设备→一代理、批量解绑、代理测速（`POST /mobile-network/test`）、按用户批量分配设备（`/mcc/api/device/org/update`）、可分配设备列表。
- **没有，需新增**：账号→空闲设备**自动匹配**、设备→代理**自动匹配**、账号与代理**一步绑定**、绑定后**自动登录**、批量绑代理时**强制容量上限**。

## 4. 目标架构

```
callfans-lite/
├─ app/            Electron 主进程 + 渲染进程（Vue 3 + Ant Design Vue 4.2.x + 自有主题）
│  └─ main/        进程管理（拉起 Java）、托盘、自动更新、环境检测、adb 桥接
├─ backend/        Java 后端（来自 test 分支，新增 lite profile）
├─ scripts/        自动化脚本（来自 `sma_autoui/script`，77 个，Python 子进程；协议见 §4.2.3）
├─ sma-autoui/     脚本运行库（你们维护；Lite 改造见 §4.2.10；锁版本后随包）
├─ design/         界面设计（v2，草案）+ 方案文档；旧设计与原型在 design/_废弃/
├─ bridge/         本地 adb 桥接原型（将并入 app/main）
└─ docs/           本文档以外的专题文档
```

运行时：Electron 主进程拉起 **Java（内置 JRE17，`127.0.0.1`）**；任务调度、adb/Appium 管理都在 Java 内；脚本由 Java 以子进程方式调用内置 Python 3.12；另有**内置 Redis 兼容进程**（脚本与 Java 共享 key，§4.2.10）；数据目录 `~/.callfans/{db/app.sqlite, files/, logs/tasks/, rpa/scripts/, config.json}`。

**切换原则**：每个中间件 = 一个接口 + 两个实现；`callfans.{cache,db,storage,job} = local | redis | mysql | minio | xxl`，**默认 local**；设置页写入 `config.json`，重启后端生效；切换前先「测试连接」。

### 4.1 中间件替换矩阵（轻量版：零外部中间件；RPA 由 Java 调度，Python 只作为脚本子进程）

| 现有 | 轻量实现 | 做法 | 切回高性能时的数据 |
|---|---|---|---|
| Redis 缓存 | ~~Caffeine~~ → **内置 Redis 兼容进程**（脚本与 Java 共享 key，见 §4.2.10） | **不再做 `CacheClient` 门面**：backend 本来就经 `spring.data.redis.*` 连接，`callfans.cache.mode=local` 时启动内置进程并改写这几个属性，约 530 处 `redisTemplate` 调用**无需改动**（已实现并测试，见 `framework/.../cache/lite`） | 临时数据，**不迁移**；切换后需重新登录、在途任务可能中断 |
| Redisson 锁（约 18 处） | JVM 本地锁 | `ReentrantLock` / 按 key 分段锁 | 无 |
| Redis pub/sub（WebSocket 扇出） | Spring `ApplicationEventPublisher` | 进程内事件 | 无 |
| 4 处 Lua（`TokenBucketLimiter`、`CacheService`、`TaskTimeoutGuardService`） | Java 原子操作 | `compute` / `synchronized`，单机语义等价 | 无 |
| MySQL | **SQLite 单文件** | WAL、写连接池 1 个、高频写批量；三 schema 合并；方言 SQL 用 MyBatis `databaseId` | **需迁移**：SQLite → MySQL 导出工具，按表迁移并校验行数 |
| MinIO / `OssUtil` | 本地磁盘 | `ObjectStorage` 接口；`/files/**` 带过期签名 | **需迁移**：本地目录按原 key 同步到 MinIO |
| XXL-JOB | Spring `TaskScheduler` + `jobs.yaml` | 约 15 个 `@XxlJob` 配置化；需持久化的状态存 SQLite（重启补跑） | 无业务数据；注意切换瞬间重复 / 漏触发 |
| RabbitMQ / Celery（RPA 侧） | **Java 本地执行器 + 复用 Java 现有排队与准入**；脚本仍是 Python 子进程 | RabbitMQ 实际未使用；Celery 的队列、并发、定时、取消、日志由 Java 替代，详见 §4.2 | 无业务数据；运行中任务在切换时需先等待结束或取消 |

**前提（需确认）**：① 轻量版只面向单机，不需要多实例与分布式锁；② 现网 XXL-JOB cron 可导出；③ Redis 中没有必须持久的业务数据（核对 `TaskLog` 先 APPEND 到 Redis、草稿缓存）；④ **内置 Redis 兼容进程能过 Redisson 与 4 处 Lua（未验证，见 §4.2.17）**。

**切换向导（不是只改配置）**：测试连接 → 确认目标为空或明确覆盖 → 自动备份 → 维护模式停写 → 迁移（DB、文件）→ 校验（行数、文件数/哈希）→ 写 `config.json` 并重启 → 保留旧数据、支持一键回退。缓存 / 锁 / 定时只需重启生效。

**降级备选**：若阶段 2 的全量 Mapper 回归显示 SQLite 方言差异不可控，退到 **H2（MySQL 模式）**，同为纯 Java 内嵌，原生多 schema、无单写者限制。

### 4.2 RPA 替换与任务执行（整合版 v3，取代此前全部 4.2.x 草稿）

> **依据**：只读阅读三个代码库——`callfans-rpa`（`dev/云机隧道-lja`，及其祖先分支 `feature/upgrade-py312-appium3x`）、`sma_autoui`（脚本运行库与脚本源码，`master`，版本 1.3.2）、`callfans-standard`（Java，`test`）。流程细节见 `design/任务全流程.md`。
> **标记**：【现有】已存在，不动 · 【新增】Lite 要做 · 【删除】要剔除 · **（未验证）**没读到或没实测。
> **没有任何实测数据**：并发、内存、延迟、体积、工期都是估算。

#### 4.2.0 结论
1. **设计上可以全量替换 RPA**，但「执行得和以前一模一样」**目前不能保证**：必须拿到现网 `sma-autoui` 版本、`rpa_process` 的 `id/name/配置`，并在真机、云机、Windows、macOS 上联调后才能确认。
2. **RPA 只是执行器**：排队、槽位准入、超时兜底、账号状态联动、终态处理 Java 本来就有。Lite 不新建调度器，只新增「本地执行器」，其余复用。
3. **「脚本是纯 Python 文件」不成立**：脚本运行在公网 PyPI 包 `sma-autoui`（2 万行框架）之上，它直连 MySQL、Redis、LLM、飞书、代理并回调 Java。**必须同时改这个库**（你们维护）。
4. **「零外部进程」不成立**：为让脚本与 Java 共享 Redis key，需要一个**内置 Redis 兼容进程**（取代 Caffeine）。
5. RabbitMQ 现网从未生效；Java 的「消息」是进程内 Spring 事件（RocketMQ 已注释）；**都无需替换**。
6. 首版**不做** `RPA_MOBILE` 流程、数据中心统计（TDengine）、历史任务/日志导入（**已决**，见 §1 决定 9）。

#### 4.2.1 事实基线
| 对象 | 事实 |
|---|---|
| `callfans-rpa` | Django + Celery（3 个 worker 共 150 槽位，gevent）+ Redis + MySQL；RabbitMQ 配置被后面的 Redis 配置覆盖，从未生效；其 `feature/upgrade-py312-appium3x` 分支已被当前分支包含，自身只改了 Python 3.12、Appium 3.8.0、uiautomator2 8.7.0、images 插件、`pydantic-ai` |
| 脚本源码 | **在 `sma_autoui/script/`**，不含 `test/` 共 **77 个**、15 个平台（tiktok 20、xhs 13、fb 9、weibo 7、coolapk 7、ins 5、douyin 5…）。`script/sync_rpa_process.py` 把 `code` 同步到 `rpa_process` 表（只更新已存在的同名记录、不新增）。**Java 引用的是 `rpa_process.id`（UUID），UUID 与平台侧 `variables/flow` 只存在于数据库**。旧 WMS 登记表里的 22 个文件只是历史入口 |
| `sma-autoui` | 版本 1.3.2（master）；PyPI 最新 1.3.0 与 master 有 51 个文件内容不同。**现网实际版本未知**（Dockerfile 写 `>=0.8.0`、未锁版本，且 1.3.0 要求 `numpy>=2.5.4` 与 requirements 钉的 `2.2.6` 冲突，说明现网用的是更早版本） |
| Java | 排队/准入/超时/终态已有：`SlotAdmissionService`、`BoardQueueService`、`TaskExecutorService`、`TaskTimeoutGuardService`、`SyncTaskStatusListen`；对 RPA 的调用 `RpaClient` 约 15 个文件、51 处 |

#### 4.2.2 架构分层
```
Java 现有链路【不动】                                       本地执行器【新增】
入口 → 建 SystemTask/Log → SystemTaskConsumer            ┌──────────────────────────────┐
  → 设备占位 task/{ip} + DB 忙检查                        │ 本机并发门（全局 8 / 实例 2）│
  → SlotAdmissionService（全局20/板卡5）→ 入板卡 FIFO     │ 同设备互斥（执行器强制）     │
  → AIBOX 开机/换IP → 素材推送  ───────────────────────▶ │ adb/Appium 管理、连设备      │
  → TaskExecutorService.execute（替换 runProcess）        │ 起 python 子进程、日志、取消  │
  ◀── LoopTaskStatusEvent(state,endTime) ────────────────┴──────────────────────────────┘
  → SyncTaskStatusListen（三表联动、设备池、风控、通知、释放槽位）【不动】

脚本进程（sma-autoui）  ──HTTP──▶  Java：上传产物、登录态/技能库接口、adbd/restart、实时 ingest
                        ──Redis──▶ 内置 Redis 兼容进程（与 Java 共享 sma:* 与 dispatch:live:*）
```
**进程**：Electron + Java（含执行器）+ **内置 Redis 兼容进程** + 1 个共享 adb server（5037）、N 个 Appium(Node) 实例池 + 每个运行任务 1 个 Python 进程。**无常驻 Python 服务**（实时大屏 Hub 不起，见 4.2.6）。uiautomator2 是 Appium 的 driver，不是独立进程。

#### 4.2.3 任务全流程（9 步）
1 触发（日程 / 事件 / 立即执行 / 账号侧）→ 2 建任务记录 → 3 设备占位与忙检查 → 4 槽位准入（满则入板卡 FIFO，60 分钟超时）→ 5 云机开机与 IP 校准 → 6 素材推送 → 7 **本地执行器**（并发门 → adb/Appium → 连设备 → 起脚本）→ 8 回填状态、设备池 ACTIVE、注册超时兜底（20 分钟首探，约 5 小时强制失败）→ 9 终态事件 → Java 终态链路 → 释放槽位并唤醒排队。
**执行命令**：`python -u main.py -j <jobId> -d <设备> -s <systemPort> -a <adbPort> -p Android -ver <版本> -u http://127.0.0.1:<appium>/wd/hub -v {} -<变量> <值>…`（参数协议由库的 `config/script_args.py` 定义，与现网一致）。
**设备地址契约**：云机 = 本机隧道执行 IP + 端口；其余 = `deviceIp:5555`。

#### 4.2.4 并发：四层，任务须同时通过
| 层 | 含义 | 默认 |
|---|---|---|
| 云机盒子 | 全局运行 / 单板卡容量（`ArmServer.maxConcurrency`，仅 AIBOX_L02） | **20 / 5**【现有】 |
| 平台 ADB 额度 | 云机 ADB 并发，每板卡 | **4**【现有】 |
| 本机 Appium | 全局 / **单实例会话上限**（Appium 实例池，实例间**负载均衡**，共用 adb 5037，**不再按板卡分片**，§4.2.8） | **8 / 2**【新增，估算，待基准测试】 |
| 同设备 | 同一设备同时 1 个脚本 | 1（执行器强制） |
- **Appium 与板卡解耦（已决）**：不再有「板卡 → adb 端口 / Appium 端口」映射；板卡只是排队与准入概念。
- 单机预期稳定上限约 20–30 个并发**（估算）**；更多用高性能模式。多个 Appium 共用一个 adb 是否稳定**（未验证，现网没这么做）**。
- **单个脚本进程内存**：脚本会起 Appium 会话，部分用 OCR 模型，可能显著高于最初假设的 150–300MB**（未实测）**，全局并发 8 仍是暂定值。
- **已取消**派发节流（`DISPATCH_RPC_PERMITS=80`）；风险：300+ 设备同时触发时 SQLite 写入峰值。

#### 4.2.5 排队、超时、取消、恢复
- 排队超时 **60 分钟**（沿用 Java）；账号侧也走准入与排队，登录排队时账号状态复用 `BE_LOGIN` + 排队原因字段，队列纯 FIFO。
- 超时：执行器硬超时默认 24 小时（可配）；Java 兜底约 5 小时。
- **时间窗** `startTime/endTime` 生效：`startTime` 前不执行，`endTime` 到仍在排队则失败；运行中的不打断。
- **取消**：幂等、不抛异常；先落库取消，再 `destroy`，5 秒后强杀并杀整棵进程树；**必须秒级终态并立即释放同设备占位与槽位**（风控退出会等原任务终态后才发离场脚本）；**还要清理 Appium 会话 / 设备上残留的 UIA2 服务**（否则下次起任务报会话冲突）。
- **启动恢复**：运行中且无进程的任务置失败；按 pid 文件清理残留 Appium/python；账号 `BE_LOGIN` 且无进程置 `LOGIN_FAILE`。
- **同设备占位**：Java 现有占位 key 只有 1 小时有效期而任务可跑 5 小时（现网薄弱点）；Lite 改内存占位，由执行器在进程存活期间持续持有。

#### 4.2.6 日志、事件流与结果
**日志流（原始输出）**：每任务一个文件，逐行 flush；SSE 实时推送（`Last-Event-ID` = 字节偏移，可续传）；排队中也有系统事件日志；单行 8KB、单任务 50MB；默认保留 30 天 / 2GB；目标延迟 ≤1 秒**（未实测）**。**必须脱敏**：名称含 `password/passwd/pwd/twofa/token/secret/key` 的变量值替换为 `***`（现网会把含密码的完整命令行写进日志）。

**事件流（结构化，实时大屏 Hub 的替代）**——**已决：Java 兼容 ingest，不起 Python Hub**
- 脚本侧 `publish_task / publish_ai / publish_error` 产生事件（`lane` ∈ task/ai/error、`title`、`subject`、`result`、`phase`、`detail`、`shots[{name,path}]`、`meta`、`ts`）。
- **Java 必须实现的脚本侧接口**：`POST /jobs`（注册）、`POST /ingest`（`events` 为空 = 10 秒心跳；响应 `job:false` 会触发客户端重注册）、`POST /jobs/{id}/finish`、`GET /health`；**注册超时 1.0 秒、上报超时 1.5 秒**，只做内存写入立即返回，落盘异步。
- **地址**：客户端 `HUB_URL` 写死 `http://127.0.0.1:8765`、不读环境变量；**改库读 `LIVE_HUB_URL`**（默认 8765）。
- **与 Hub 不同的设计**：内存环形缓冲 300 条 + 追加写 `<jobId>.events.jsonl`（单任务上限 5000 条 / 50MB）供回看；截图**登记时复制到任务目录**（扩展名限 png/jpg/jpeg/webp/gif，单任务最多 400 张）；**截图路径只允许在任务工作目录 / `SMA_ARTIFACT_DIR` 之下**（Hub 不限制目录）；只接受 Java 已知且运行中的 `job_id`；以 Java 进程退出为准结束；序号由 Java 分配；绝不把本机路径返回浏览器。
- **观看接口**（走 Lite 鉴权）：`/social/task/run/tasks/{id}/events/stream`（SSE）、`/events?offset=&limit=`、`/shots/{shotId}`。
- **前端只做时间线**：任务页「过程」页签，按序号排列，`lane` 三种样式（错误红色）、`detail` 折叠、截图缩略图可放大、可按 `lane` 筛选；**不解析 `meta`**（原样 JSON 展示）；不复刻 Hub 页面。
- **前提**：现网版本须含 Hub（1.3.0 用的是 `board.py`，每个脚本自起 Web 服务，不走此协议）。

**结果回传**（沿用现有约定，脚本不改）：发帖链接 = 日志 `TEXT_LINK>…<TEXT_LINK`；账号信息 = 工作目录 `base_info.json`；截图/文档/AI 信息 = 脚本直调 Java 上传接口，路径里的 `rpaTaskId` = `-j` 传入的 `jobId`（**必须写入 `SystemTaskLog.rpaJobId`**）。
**终态事件** `LoopTaskStatusEvent` 必须带 `state`、`endTime`；子任务查询字段保持 `id/start_time/finish_time/phone_ip/state/remark`；聚合优先级 `FAILED > TIMEOUT > CANCELED > SUCCESSFUL`。

#### 4.2.7 定时（替换 XXL 动态注册）
- 日程是**循环日程**（MINUTE/DAY/WEEK/MONTH/SINGLE）：每次触发**先算下次时间再执行**，随机延后进延迟队列，脱离期跳过，计划全部结束置 `EXPIRE`，同一日程串行。事件是**一次性**动态任务，触发后立即停止。
- **已决：每个日程一个定时**（Spring `TaskScheduler`），触发后改写下一次；日程超过 5000 再评估换「最近到点」单定时器。替换 `CallfansJobService.add/update/start/stop/remove`。
- **错过触发**：晚 ≤ **15 分钟**仍执行，超过丢弃（比 XXL 的 `DO_NOTHING` 宽松，已确认）；休眠恢复由 Electron `powerMonitor` 通知。
- 社媒模块 `@XxlJob` 共 **16 个**（其他模块未统计）：动态已证实 2 个（`taskServiceJob`、`dispatchEventJob`）、待读 2 个（`clueConvertDispatchJob`、`liveRoomViewerMonitorJob`）；固定周期约 11 个，**cron 需你从 XXL 调度中心导出（未提供）**；`taskScanServiceJob` 删除。
- 保留的 `@Scheduled`：待办扫描（10 秒）、板卡队列对账（2 分钟）、清理僵尸占位（2 分钟）。

#### 4.2.8 adb / Appium / 云机
- **Appium 实例池与负载均衡（已决）**：所有实例连同一个 adb server（5037，云机只有一条 adb transport，不能多 adb server），任何实例可驱动任何设备。**不建反向代理**（WebDriver session 有状态）：任务启动时由执行器选实例并**租用到任务结束或取消**，把 `-u http://127.0.0.1:<端口>/wd/hub` 传给脚本。选择规则：**最少会话数优先，并列时轮询**，跳过「排空 / 异常 / 已满」实例；`systemPort` 等端口从全局池租用，与板卡无关；同设备互斥不变。实例数配置最小 / 最大，按需启动。
- **Appium 进程控制台（新增）**：列表（端口、PID、状态、运行时长、当前会话数、绑定任务与设备、CPU / 内存）；操作（重启、停止、**排空**、清理残留 session）；Appium 输出写文件，页面 SSE 实时查看（沿用偏移续传与脱敏）；实例崩溃自动拉起，其上任务按失败处理走现有终态链路。会话列表接口（Appium 的 `GET /sessions`）**未验证**。接口前缀 `/social/task/run/appium/*`，页面待原型阶段设计（当前不动原型）。
- Appium：状态机 `Stopped→Starting→Ready→Failed`，`/wd/hub/status` 判就绪，30 秒探活，连续 3 次失败重启并把**该实例上**运行中任务置失败；**必须 `--base-path /wd/hub`**；启动参数沿用现网；用 `appium driver install` 安装，**不用 npm 的 `--drivers`**（会静默失败）。
- **运行时联网下载（已决）**：Python、adb、Node（及 `sma-autoui` 的 pip 依赖、Appium / uiautomator2）**不进安装包**，首次启动由 Java 下载器安装；安装包只保留 Electron、前端、JRE、jar、内置 Redis 兼容进程。机制：① 安装包内置**版本清单**（组件、版本、各平台下载地址列表、**sha256 写死**，镜像被篡改也过不了校验）；② 地址顺序：**国内镜像 → 官方源 → 自有地址**，镜像根地址可在 `config.json` 配置（企业可指向内部镜像）；③ 断点续传、进度、重试、支持代理，失败提示组件名与地址；④ 保留离线包导入；⑤ pip / npm 走国内镜像（阿里云 / 清华 pip，npmmirror）；Python 用 python-build-standalone 类的可再分发构建。**adb 的国内镜像未验证**，不行则放自有对象存储 / CDN。复用下面的「环境检测 → 一键安装」。
- 环境检测：adb、Python 3.12、Node ≥20.19、Appium 3.8.0、uiautomator2@8.7.0、images 插件、`ANDROID_HOME/JAVA_HOME`、端口占用、**内网可达**；缺失可一键安装；提供离线包导入。
- 本机隐式板卡：adb 共享 **5037**，退出时**不 `kill-server`**。
- 库执行 `adb -s <设备> -P <adbPort>`，**不会替你连接**：执行器必须保证对应端口的 adb server 已认识该设备，且 `adb`、`python` 在脚本进程的 `PATH` 里。
- **云机**：Java 建 SSH 隧道（`publish` 模式，5555 起 1024 个端口），**`channel-only=true`：Java 不 `adb connect` 云机**，建好后 `adb disconnect` 让出唯一的 adbd 传输。Lite 必须：**关闭 `clear-local-adb-transport`**（否则清掉执行器的连接）；`TaskServiceJob` 触发前的 `ConnectCmd` 对云机跳过；隧道引用计数，最后一个任务结束后保留 10 分钟。
- **脚本会话恢复时会自己 `adb connect` 并调用 Java 的 `/social/device/adbd/restart`**：是否会顶掉执行器对云机的连接**（只读到调用点，未验证，需真机测）**。

#### 4.2.9 账号侧 4 类下发（登录 / 同步 / 设置 / 发帖）
- **走准入与排队**（已确认）：排队键从 `SystemTaskLog.id` 泛化为 `execId`（账号侧取 `AccountInfo.id`），放开「`SystemTask` 为空则跳过入队」，4 个入口改走 `TaskExecutorService.execute`。
- 改事件驱动，替换 10 秒轮询与 30 分钟上限；修现网 3 处缺陷：`WAITING` 被提前当成结束、`Timeout` 未映射、内存延迟队列重启即丢。
- 登录态由脚本写库改为走 Java 接口（见 4.2.10），Java 成为 `login_status` 的唯一写入方。

#### 4.2.10 脚本运行库 `sma-autoui`：对 Java 的影响
**外部依赖（脚本进程直连）**
| 依赖 | 用途 | Lite 处理 |
|---|---|---|
| MySQL（`pymysql`，库名默认是 Java 的库，表名前缀 `social_`） | 65 个脚本通过 `LoginChecker` 读写 `account.login_status`；`tiktok` 健康检查写 `risk_level`；技能库 3 张表（`social_agent_skill/method/task_usage`，含 `ON DUPLICATE KEY UPDATE`）；指标表；4 个脚本直写业务表（舆情、酷安热榜等） | **已决：改走 Java HTTP**（库的 `Database` 抽象出 `http` 后端，upsert 改后端无关） |
| Redis | 跨设备去重账本 `sma:shared:*`、已看清单 `sma:seen:*`、上报 `dispatch:live:*`；**Java 的 `LiveRoomViewerMonitorJobHandler` 读 `dispatch:live:*`**（6 个脚本用） | **已决：内置 Redis 兼容进程**，Java 也改连它（`CacheClient` 门面保留，高性能模式换真 Redis） |
| Java HTTP | 上传截图/文档（36 个脚本）、`/social/device/adbd/restart` | 保留；**库不读 `SERVER_URL` 环境变量**，需改库 |
| LLM / 生图 API | 12 个脚本，需外网 | **已决：用户在设置里填密钥，环境变量注入**；库内硬编码默认密钥须去除 |
| 飞书、SOCKS 代理、SFTP、TDengine | 通知、`PROXY_ENABLED` 默认指向内网代理、文件传输（用途待核）、统计 | 通知与代理默认关闭；TDengine 不进 Lite（不做数据中心统计），相关调用 fail-open 或随页面移除；SFTP 待核 |

**安全**：公网 PyPI 已发布版本里**硬编码了 LLM / 生图 API 密钥与飞书 Webhook / 签名密钥**（我不复述任何值），应视为已泄露，**需你方作废并轮换**。

**要改库（你们维护）的清单**：① 新增 `lite` 网络模式：`SERVER_URL`、Redis、DB 后端、表前缀等优先读环境变量（当前它们只由 `NETWORK_MODE` 选一套写死的地址表，注释写「优先读环境变量」与代码不符）；② `Database` 增加 `http` 后端；③ 去密钥化默认值；④ `LIVE_HUB_URL` 可配；⑤ 版本锁定并产出可复现依赖清单（`numpy`、`pydantic-ai-slim`、`onnxruntime` 等）；⑥ `NETWORK_MODE` 默认值不一致（`get_network_mode` 默认 `solo-net`，初始化默认 `host`），执行器必须显式设置。**环境变量名随版本变化**（master 为 `NOTIFY_ENABLED`，1.3.0 为 `SMA_NOTIFY_ENABLED`），以最终锁定版本为准。

**Java 必须新增**：脚本侧 HTTP 接口（登录态读/写、`risk_level`、技能库与使用登记；4 个直写业务表的接口**视首版是否带这些脚本**）；Hub 兼容 ingest（4.2.6）；脚本列表接口（替代 `getProcess`，返回 `{id,name}`，`version=latest`）。
**Java 必须保留**：上传接口（`job_id` ↔ `rpaJobId`）；`adbd/restart`——**语义重新定义**：云机 = 请求云机平台重启 adbd，本机 USB/局域网设备 = 明确返回「不支持」，否则脚本恢复流程白等 30 秒。
**执行器启动脚本时注入**：`PATH`（随包 `adb`、`python`）、`ANDROID_HOME`、`JAVA_HOME`、`PYTHONUNBUFFERED=1`、`PYTHONIOENCODING=utf-8`、`lite` 模式下的 Java/Redis 地址、`NOTIFY_ENABLED=0`、`PROXY_ENABLED=0`、`LIVE_BOARD_ALL=1`、`LIVE_HUB_URL`、`TDENGINE_*` 留空、LLM/生图密钥与地址、`SMA_ARTIFACT_DIR`、显式 `NETWORK_MODE`。

#### 4.2.11 数据、接口、存储
- 执行记录用 Java 现有表（`SystemTask / SystemTaskLog / DispatchJobTask / AccountInfo`），**不新建 `rpa_job/rpa_task`**；Lite 新增：脚本表（**保留原 `rpa_process.id`**）、任务表补列 `post_link / base_info_json / log_path / log_size / exit_code`（**列名为设计，未对照表结构**）。
- 前端接口前缀 `/social/task/run/*`：提交、重跑、取消作业/子任务、列表、详情、分页日志、日志 SSE、事件 SSE/分页、截图、排队快照、统计、设置、环境检测与安装、脚本列表。
- 权限在接口层校验；现网 RPA 接口全是 `AllowAny`，Lite 必须补鉴权。
- 数据范围：首版只导入配置类数据（账号、设备、应用管理、脚本、日程）；任务记录、日志、素材不导入。

#### 4.2.12 要剔除的 RPA 代码（Java）
`RpaClient` 约 15 个文件、51 处调用（`cancelJob` 21、`getTasks` 11、`runProcess` 7、`getJobResult` 7、`getLink` 2、`getProcess` 1；`DispatchCoreServiceImpl` 单文件 9 处 / 6387 行）· `MobileRpaClient`、`MobileRpaService`、`RpaBoardRegistrationService`、`executeRpaWithBoardFallback`、`rpa:board:*` · `taskScanServiceJob` · `/task/callback` · `callfans.rpa.baseUrl`。板卡与 Appium 端口映射不再需要（Appium 由本机自起）。

#### 4.2.13 包体（估算，仅后端 jar 为实测）
后端 fat jar 实测 **170MB**（含 dubbo、rocketmq、redisson、xxl-job 等，需瘦身）。估算：Electron 外壳 + 前端 80–110MB、精简 JRE 40–60MB、瘦身后 jar 90–130MB、adb 15–30MB、Node 30–40MB、**Python 运行时 + `sma-autoui` 依赖（opencv、onnxruntime+OCR 模型、pandas、numpy、pydantic-ai、selenium、lxml）130–200MB**、内置 Redis 兼容进程若干 MB，**若全部内置，安装包合计约 400–600MB**。**现决定 Python（含依赖）、adb、Node 联网下载，不进安装包**，安装包约 **230–330MB**（估算，未实测）；首次启动需下载约 Python/依赖 130–200MB + adb 15–30MB + Node 30–40MB + Appium 150–250MB。Appium 3.8 + uiautomator2 驱动约 150–250MB **不进安装包**，首次联网下载。Windows、macOS x64、macOS arm64 各一份。

#### 4.2.14 已确认的决定
| 事项 | 决定 |
|---|---|
| RPA | 废弃；Java 里全部剔除，不做适配器 |
| 排队 / 准入 | 复用 Java 现有；账号侧也走准入；纯 FIFO；登录排队复用 `BE_LOGIN` + 原因 |
| 并发 | 云机 20/5、平台 ADB 4 保持；另加本机 Appium 实例池（全局 8 / 单实例 2，负载均衡，估算） |
| 排队超时 / 时间窗 | 60 分钟；时间窗生效 |
| 派发节流 | 取消 |
| 脚本 | 源码在 `sma_autoui/script/`；保留原 UUID；只运行内置 / 已签名脚本；`RPA_MOBILE` 首版不做 |
| 脚本运行库 | 你们维护，可改；Lite 模式 + Java HTTP + 去密钥化 |
| 存储 | **内置 Redis 兼容进程**（取代 Caffeine）；MySQL 访问改 Java HTTP；Java 侧仍用 SQLite |
| 密钥 | 轮换；用户在设置里填 |
| 实时大屏 | **Java 兼容 ingest**；前端只做时间线 |
| 旧回调 | 带截图/日志的签名回调删除 |
| 定时 | 每日程一个定时；错过阈值 15 分钟 |
| 后台 | 托盘常驻，有任务时阻止休眠 |
| 平台 | Windows + macOS（x64/arm64），首次联网安装 Python / adb / Node / Appium（国内镜像优先），提供离线包 |
| 设备范围 | **B：只带设备使用面**（CLOUD_PHONE、AIBOX_L02、局域网真机 + **首版新增 USB 真机**）；不带 ARM 服务器/节点/镜像/磁盘/BMC/Harbor/DHCP 基础设施管理（留给高性能模式）；见 §4.2.19 |
| 网络前提 | 云机盒子 / ARM 服务器 / 云机平台在内网（`172.25.x.x`），**用户须在内网或 VPN** |
| 首次启动 / 登录 | **已决：云账号即登录**（对接平台 API，consumer Realm，授权码 + PKCE）；首个云账号成为 `userId==1` 超级管理员，不再有本地管理员密码；首次必须联网，之后有离线宽限；详见 `design/登录注册对接方案.md`（多用户、宽限时长、停用处理、租户端、模型 Key 仍待定） |
| 后端基线 | **新建独立工程 `callfans-lite`，从 `callfans-standard` `test` 分支复制**；不修改 standard / socialmedia / platform；上游更新如何同步**未定** |
| 历史数据 / 统计 | 首版只导入配置类；不做数据中心统计（TDengine 不进 Lite） |

**已作废（勿再引用）**：自建 Dispatcher / DeviceLock / BoardGate、`rpa_*` 新表、`/rpa/v1/*`、`@@RESULT`、排队 2 小时、Redis→Caffeine、「脚本不用从库导出 22 个」、「注入 `SERVER_URL` 即可」。

#### 4.2.15 阶段 3 任务清单（**工期未重估**）
3.0 脚手架 + 示例脚本 · 3.1 Adb/Appium 管理（**Appium 实例池 + 最少会话优先的负载均衡，替代分片**；先验证多 Appium 共用 adb 5037）· 3.2 设备连接（本机 / 局域网 / 云机隧道）· 3.3 本地执行器（并发门、同设备互斥、起进程、取消含清理会话、超时）· 3.4 日志（SSE、脱敏）· 3.5 结果回收与终态事件 · 3.6 启动清理与恢复 · 3.7 排队键泛化（`execId`，账号侧准入）· 3.8 XXL 替换（动态注册 + 固定周期）· 3.9 接口与鉴权 · 3.10 环境检测与安装 · 3.11 **删除 RPA 调用**（按文件拆多个小 PR，先补取消 / 风控 / 终态路径测试）· 3.12 脚本导入（保留 UUID、扫描硬编码地址）· 3.13 基准测试（含「一次触发 300 台」）· **3.14 LiveIngest**（4 个端点 + 事件落盘与截图复制 + 3 个观看接口 + 路径校验，估 4–5 个工作日；验收用**真实的 `hub_client.py`**连 Java）· **3.15 脚本侧 Java HTTP 接口**（登录态、`risk_level`、技能库）· **3.16 `sma-autoui` Lite 改造**（4.2.10 清单）· **3.17 内置 Redis 兼容进程选型与集成**（Windows/macOS 可分发、许可、Redisson 锁/pubsub 与 Java 4 处 Lua 兼容）· **3.18 mobile 按 B 裁剪** · **3.19 USB 真机接入** · **3.20 `mobile.*` 配置文件外置（无默认凭据、文件权限、日志脱敏）** · **3.22 运行时下载器（版本清单 + sha256 校验 + 镜像回退 + 断点续传 + 离线包 + 进度页，估算 4–6 天）** · **3.21 Appium 进程控制台（后端约 3–4 天 + 页面约 2 天，估算；原型待定）** · 前端时间线 2–3 个工作日归阶段 4。

#### 4.2.16 需要你提供 / 回答
| 事项 | 卡住 |
|---|---|
| **现网 `sma-autoui` 版本号**（`pip show sma-autoui`）| 所有库行为结论、Hub 是否适用、依赖锁定 |
| **`rpa_process` 的 `id / name / variables / flow`** | 保留 UUID、平台侧参数配置（代码可从 git 取） |
| XXL 调度中心 cron 导出 | 固定周期任务迁移 |
| 4 个直写业务表的脚本与技能库：首版带不带 | Java 脚本侧接口范围 |
| 云机平台 / AIBOX 的访问地址与凭据样例（可脱敏） | 3.20 配置键清单与联调 |
| 真机 / 局域网设备 / 云机各 1 台 | 多 Appium 共用 adb 验证、会话恢复是否顶掉云机连接、基准测试 |
| 作废并轮换已泄露的密钥 | 安全 |
| 复制进新工程后，原工程更新如何同步 | 长期维护 |

#### 4.2.17 未验证清单
1. Java 侧数字（Redis 约 530 处、Mapper 100 个、方言 SQL 10–15 处）来自第一版 PLAN，**未核对**；`DispatchCoreServiceImpl`、`SyncTaskStatusListen` **只读了一部分**；`mobile` 模块**只读了结构与关键入口，未通读**（见 §4.2.19）；按 B 裁剪时 `MobileDeviceServiceImpl`（7417 行）里三套体系的分支边界**尚未确认**。
2. 所有并发、内存、延迟、体积（除 jar）、工期。
3a. **运行时联网下载**：adb 是否有可靠国内镜像；macOS Apple Silicon 上下载来的 adb / Node / Python 二进制能否直接运行（签名与 Gatekeeper）；Windows 杀毒 / SmartScreen 是否拦截用户目录下新下载的可执行文件；VPN 下能否访问外网；首次下载总耗时与失败率。
3. 多 Appium 共用一个 adb 5037 是否稳定（**现为负载均衡方案的前提，须最先验证**）；单实例稳定会话数（3–5 为估计）；脚本会话恢复的 `adb connect` 是否顶掉云机连接。
4. 内置 Redis 兼容进程：**协议兼容已验证**（`spikes/redis-compat`：Redis 6.2.11 经 Rosetta，Spring Data Redis 常用结构、backend 的 4 段 Lua、Redisson 3.26.1 的锁含看门狗 / 唤醒 / topic，共 17 项全通过）；**仍未验证**：Windows（只有 5.0.14.1 的第三方构建）、**原生 arm64（现成构建依赖 Homebrew openssl，不能发行，需自行构建）**、持久化与崩溃恢复、性能、真实 backend 集成、二进制来源与许可（须钉在 BSD 版本）。
5. 账号表是否有字段承载排队原因；`SystemTaskLog` 等是否有 `post_link` 等列。
6. `clueConvertDispatchJob`、`liveRoomViewerMonitorJob` 是否动态注册。
7. `wms/apis/tasks.py:125` 对时间的 `-8h` 修正原因（影响时间窗）。
8. 社媒平台不依赖旧回调，是你的判断，代码里无法确认。
9. 事件落盘体积（`publish_*` 调用量、`detail` 长度、截图大小与张数）。
10. `ai_trace_report.py`、`task_report.py` 是否还有 Hub 之外的上报通道。

#### 4.2.18 主要风险
SQLite 单写者与方言 · 300 台同时触发的写入峰值 · 云机 adb 连接被 Java 清理逻辑或脚本恢复误断 · 大批量事件 / 登录排队超时 · Windows 进程树与 Appium 差异 · **安装包体积与首次联网安装** · 内置 Redis 兼容进程的兼容性与跨平台分发 · 现网版本与 master 不一致 · 现网 RPA 接口无鉴权 · 密码经命令行传递与日志泄露 · 公网已发布密钥泄露 · `DispatchCoreServiceImpl` 改动回归面大。

#### 4.2.19 `mobile` 模块实读结论（范围与「含云机全套」的真实含义）

> 依据：`callfans-standard/mobile`（`api` 142 个 java、`server` 359 个 java，server 约 **4.3 万行**）。只读了结构、客户端接口、枚举、配置键与关键入口，**没有通读实现**；`MobileDeviceServiceImpl`（7417 行）与 `CloudAdbTunnelManager`（4215 行）只读了片段。

**一、设备类型：`ArmChipEnum` 共 6 种，分属三套体系**
| 体系 | 芯片类型 | 外部系统 / 接入方式 | 代码规模 | 任务执行路径是否依赖 |
|---|---|---|---|---|
| **自建 ARM 服务器 / 节点** | `ARM_3588`、`ARM_3399`、`C_ARM_392000` | 节点经 SSH（`ExecRemote`）、BMC（`A_ARM_3588_BMCClient` 等）、Docker（`mobile.docker.*`）、Harbor 镜像仓库（`HarborClient`，**地址写死为内网 `http://10.0.0.117:8082`**）、DHCP 租约（`Lease_Client`）；客户端 `ArmServerClient / NodeClient（688 行）/ DeviceClient（1003 行）/ ContainerClient` | `impl/arm` 973 + `image` 195 + `mount` 366 + forest 客户端 + 镜像/磁盘/BMC 等 | **不依赖**：任务直接用 `deviceIp:5555`，由 Java 本机 `adb` 连接 |
| **AIBOX_L02（盒子）** | `AIBOX_L02` | `AiBoxL02Client`；**槽位模型**（盒子是单任务：`acquireDeviceSlot`、开机/换机/IP 校准、`aibox:slotError / badSlot / adbd:restart / trace` 等 Redis key）；批量「一键新机」`AiboxNewDeviceService`（737 行，一串 adb 改机指令） | `impl/device/aibox` 737 + `MobileDeviceServiceImpl` 中的大量分支 | **依赖**：`TaskExecutorService.execute` 先 `acquireDeviceSlot` 开机，换机后会换 IP |
| **第三方云机平台** | `CLOUD_PHONE` | 平台 OpenAPI（`CloudOpenApiClient` 659 行 + `CloudApiSigner` 签名）、**SSH ADB 隧道**（`CloudAdbTunnelManager` 4215 行、`CloudAdbSshGateway` 820 行 JSch、`CloudAdbTunnel`、会话与日志）、保活 `CloudAdbKeepAliveJob`（`@Scheduled`，默认 60 秒） | **`impl/device/cloud` 13587 行**：代理（1599）、文件推送（1014）、截屏、shell、脚本、App 安装/卸载、新机、素材推送、相册截图等 | **依赖**：任务地址 = 隧道的本机端口 |
| 真机（局域网） | `REAL_MOBILE` | `ArmBean_Real`（`realDeviceIp`）；设备信息通过 Java 本机 `adb` 采集（`DeviceClient.deviceMobileReal`） | 分支很少（`ArmNodesServiceImpl`、`MobileDeviceServiceImpl`、`DeviceClient` 中几处 `case`） | 按 `deviceIp:5555` 直连 |
**USB 真机**：Java 里没有一等公民支持——`REAL_MOBILE` 是**按 IP** 注册的真机，没有 adb 序列号、USB 发现、热插拔。Lite 目标里的「USB 真机」**需要新增设备接入能力**（我没在 `mobile` 里找到现成实现，未验证是否在别处）。

**二、几件已核实的事**
1. **Java 自己在本机执行 adb**：`ExecLocal`（`ProcessBuilder`，命令数组直接是 `adb …`，依赖 `PATH`，不带 `-P`，即用**默认 adb server 5037**），被 11 个文件调用（`TaskServiceJob`、`TaskExecutorService`、`SystemTaskServiceImpl`、`MobileDeviceServiceImpl`、`MobileController`、`DeviceIpMonitorServiceJob`、`AdbDiskCheckerServiceJob`、`NetworkServiceImpl`、`ApplicationManagementServiceImpl`、`AccountUserInfoServiceImpl`、`AccountPostTaskAdminServiceImpl`）。**与已决的「本机隐式板卡共享 5037」一致**；Lite 随包 `adb` 必须在 Java 进程的 `PATH` 里，且 Java 与执行器共用同一个 adb server。
2. **`config/mq` 不是消息队列**：`NodeMQProducer` 用 `applicationContext.publishEvent`，`NodeEventConsumer` 用 `@EventListener`——**进程内事件**，无需替换（与社媒模块一致）。
3. **mobile 内的定时**：`ArmServerStateJob` 是真正生效的 `@XxlJob("armServerStateJob")`；`DeviceAutoRestartJob`、`NodeServerStatusJob`、`DeviceStateJob` 的 `@XxlJob` 已被注释；`CloudAdbKeepAliveJob` 是 `@Scheduled`。**XXL 处理器总数需把 `armServerStateJob` 计入**（社媒 16 个之外）。
4. **Redis 使用**：10 个文件，key 前缀如 `boxPendingSet:`、`boxPending/`、`device:update:`、`deviceOp:`、`mobile:power:`、`aibox:*`、`task/`、`deviceCode:`。随「内置 Redis 兼容进程」处理，与脚本共享的只有 `sma:*`、`dispatch:live:*`，这些 key 不冲突。
5. **配置里写着凭据与内网地址**（只列键名、不复述值）：`mobile.bmc.node-user/node-password`、`mobile.harbor.address/username/password/project`、`mobile.registry.email`、`mobile.data.encryptKey`、`mobile.docker.*`、`mobile.aibox.baseUrl/port`、`mobile.c_arm_392000.baseUrl/port`、`mobile.lease.dhcp.*`。**桌面应用不能把这些带进安装包**，必须由用户在首次向导/设置里填。
6. **云机 ADB 并发额度**（平台侧，每板卡 4）、`channel-only`、`clear-local-adb-transport` 的含义见 §4.2.8。

**三、「含云机全套」的最终含义（已决：方案 B）**
三套体系并没有分开，字面理解为「全带」会带上约 4.3 万行与机房运维功能。**已按方案 B 定稿**：
| 方案 | 带什么 | 不带什么 | 结论 |
|---|---|---|---|
| A 全带 | 三套体系 + 镜像 / 磁盘 / BMC / Harbor / Docker 管理 | — | **否决**：面向机房运维，桌面端用户通常没有权限也不需要 |
| **B 只带设备使用面** | CLOUD_PHONE + AIBOX_L02 + 局域网真机 + **USB 真机** | ARM 服务器基础设施管理 | **采用**。`ArmServer` 仅保留注册信息（`SlotAdmissionService` 读 `maxConcurrency`、芯片类型），提供导入 / 只读入口 |
| C 只带云机平台 | CLOUD_PHONE + REAL_MOBILE | AIBOX、ARM 全部 | 否决（AIBOX 在用） |

**四、新增风险与待办**
- **范围膨胀**：`MobileDeviceServiceImpl` 7417 行、`cloud` 13587 行，里面混着 ARM、AIBOX、云机三套分支；复制进新工程后若做 B，需要**按芯片类型切分**，不是简单删目录。
- **USB 真机无现成实现**：需新增设备发现与注册（adb 序列号、热插拔、与板卡/槽位模型的关系）。
- **`mobile.*` 凭据外置**：首次向导/设置新增云机平台、盒子、（若 A）BMC/Harbor/Docker 的配置项与校验；安装包与默认配置里**不得带任何凭据**。
- **云机开机/换机依赖外部盒子 HTTP**（`AiBoxL02Client`、`mobile.aibox.baseUrl`），需内网/VPN（已写入网络前提）；环境检测要增加「盒子可达」「云机平台可达」。
- **阶段 3 清单补充**：**3.18 mobile 模块按方案 B 裁剪**、**3.19 USB 真机接入**、**3.20 `mobile.*` 配置外置与首次向导**。工期**未估**。

**五、仍未读**：`MobileDeviceServiceImpl`、`CloudAdbTunnelManager` 的实现细节；ARM 服务器的 BMC 与 Docker 流程；`AiboxNewDeviceService` 之外的新机逻辑；`CloudPhoneProxyService`（代理）；`ws` 投屏链路（`WebSocket` 相关 18 个文件）与 Lite「投屏第一版 adb 截图轮询」的关系。

**六、已决（本轮 3 项）**
| # | 决定 | 落地与代价 |
|---|---|---|
| 1 | **方案 B：只带设备使用面** | 带 CLOUD_PHONE（隧道、代理、安装、截屏、shell…）、AIBOX_L02（槽位、开机、新机）、局域网真机；**不带** ARM 服务器/节点/容器/镜像/磁盘/BMC/Harbor/DHCP 基础设施管理（留给高性能模式）。`ArmServer` 仅保留注册信息供槽位准入与芯片类型使用，提供**导入/只读**入口。DESIGN.md 「管理」菜单里的「ARM 服务器与节点、镜像管理、磁盘挂载」首版**不进 Lite**，原型与页面清单（§7）需同步删减 |
| 2 | **首版做 USB 真机接入** | 新增设备发现与注册：`adb devices` 轮询或监听、按 adb 序列号注册、热插拔、与「隐式本机板卡」及并发门的关系；任务 3.19。设备名（`-d`）用 adb 序列号 |
| 3 | **凭据只放配置文件，不做向导** | `~/.callfans/config.json`。**代价**：无连通性校验、无输入引导、配置错误只能从日志发现；**明文存凭据**。**最低限度防护（我建议，需你认可）**：文件权限仅当前用户可读（POSIX `0600`；Windows 设 ACL）、日志与设置页回显一律脱敏、安装包与默认配置**不含任何凭据**、`config.json` 不进备份/导出。环境检测页仍提供只读的「可达性检查」，不改配置 |

**由此修订**：① 4.2.14 决定表中「设备范围」改为 B；② 阶段 3：**3.18** mobile 按 B 裁剪（按芯片类型切分 `MobileDeviceServiceImpl` / `ArmNodesServiceImpl`，删除基础设施管理分支与对应 `mobile.bmc / harbor / docker / lease / registry` 配置与客户端）、**3.19** USB 真机接入、**3.20** 配置文件外置（`mobile.aibox.*`、云机平台、`mobile.data.encryptKey` 等键清单与示例，**无默认凭据**）；③ 包体：不带 BMC/Harbor/Docker 客户端后，后端 jar 的估算可略降，**未量化**；④ 4.2.17 风险新增：「`MobileDeviceServiceImpl` 按芯片类型切分的回归面」。

## 5. 技术选型（含依据与取舍）

| 项 | 选择 | 依据 / 取舍 |
|---|---|---|
| 前端框架 | **Vue 3 + TypeScript** | 现有前端是 Vue 2，团队熟悉 Vue；Vue 2 已停止维护 |
| 组件库 | **Ant Design Vue 4.2.6**（`>=Vue 3.2`） | 与现有 1.7.8 同源，迁移成本最低；其令牌体系（seed → map → alias）是本设计系统的结构来源 |
| 图标 | `@ant-design/icons-vue` 7.0.1 | 与组件库同源 |
| 图表 | **AntV G2 5.x**（或 ECharts） | 图表用库实现，不手写 SVG；规范见 design/界面设计.md §8 |
| 主题 | 自有 `ConfigProvider` 主题 + CSS 变量 | 见 §6 |
| 状态 / 路由 | Pinia + Vue Router（hash 模式） | Electron `file://` 下 history 模式不可用 |
| 桌面 | Electron + electron-builder | 一套配置同时出 exe（NSIS）与 dmg |
| 后端 | 保持 Spring Boot 3.5.9 / JDK 17；jlink 裁剪 JRE | 不动大版本，降低风险 |
| RPA 调度 | **复用 Java 现有排队/准入 + 新增本地执行器**（`ProcessBuilder` 起 Python 子进程，adb/Appium 由 Java 管理） | 废弃整个 Python 服务（Django/Celery/Redis/MySQL）；脚本仍是 Python 子进程，因其运行在 `sma-autoui` 上，无法在 JVM 内运行；详见 §4.2 |
| 投屏 | 第一版 adb 截图；第二版 scrcpy-server | 第一版链路已在 `bridge/` 验证 |

> **关于「阿里的组件库」**：本机搜索工具不可用，我没有拿到实时的 Ant Design 站点内容。以下数值是**直接读取 `ant-design-vue@4.2.6` 的源码与 `@ant-design/colors@7.2.0` 真实运行 `generate()` 得到的**，不是凭印象：种子令牌 `colorPrimary #1677ff`、圆角基准 6、控件高度 32、字号 14、线宽 1、间距单位 4；字阶 12/14/16/20/24/30/38；动效 0.1/0.2/0.3s。

## 6. 设计系统（毛玻璃）

**已迁入 `design/界面设计.md` §8**（三层质感：玻璃层只用于外壳与弹层，数据表格 / 日志 / 投屏画面用实心层；令牌三层；深色默认；「降低透明效果」开关；性能与无障碍）。旧版第一版毛玻璃的数值与原型类名对照随旧设计废弃。

## 7. 前端信息架构与页面清单

**已迁入 `design/界面设计.md` §3（功能覆盖矩阵）、§4（信息架构）、§6（页面设计）。** 旧页面清单与原型已废弃。

要点：
- 两个现有前端（平台端 `cloud_phone_web` 的 P-01…P-52、社媒端 `social-media-web-vue3` 的 S-01…S-64）的功能逐条映射到 Lite 页面 L01–L34，不带的功能写明原因；
- 导航：总览 / 设备 / 网络 / 账号 / 配对 / 日程 / 任务 / 脚本 / 内容（第二批）/ 调度（第三批）/ 设置 / 管理（仅超管）；
- **范围分批（已决）**：首批不含内容中台与调度中心；**第二批 = 内容中台（AIGC）**，**第三批 = 调度中心与遥控器**（开工前先确认业务需要）；数据中心、Python 脚本在线编辑、水印不带；Mock 抓包带；首版语言简中 + 英文；License 仍待定（见该文档 §13）；
- **角色规则**：`Role.isSuper` 决定「管理」菜单与「全部设备」范围；后端必须同步校验。

> 范围已定：ARM 服务器与节点、镜像、磁盘挂载、RPA_MOBILE 可视化流程、数据中心统计（TDengine）**首版不进 Lite**（决定 9、10）。

## 8. 配对（绑定）交互设计 —— 本次新设计

### 8.1 问题
- Java 的绑定是三个分散的接口：账号→设备（`PUT /account/bind`）、设备→代理（`PUT /mobile-network/bind`），预检在第三个接口（`POST /account/check`）。旧前端要在三个页面间切换，且**没有任何自动化**。

### 8.2 方案：一个页面完成「账号 → 设备 → 代理」
三栏并排：**账号**（按应用筛选）· **设备**（按节点，显示已绑账号与代理）· **代理**（显示容量 `n/4`、状态、测速）。

四种操作，同一套预检：
1. **拖拽**：账号拖到设备；设备拖到代理。拖动时，不能放的目标**变灰并就地写明原因**；可放的目标高亮；有提醒的（替换/迁移）用琥珀色。
2. **点选后点目标**：选中账号（可多选），点中间的设备即绑定；选中已绑设备的账号，点右边代理即给其设备绑代理。
3. **自动配对**：选一批账号 → 抽屉里**先预览**「账号 → 设备 → 代理」的配对表，可「换一组」，确认后才执行。规则：应用地区一致 → 设备在线 → 该应用在设备上无账号 → **优先沿用已有代理** → 同节点就近 → 代理容量不超 4。
4. **从别处进入**：账号页、设备页选中后点「绑定设备 / 代理」，选择会带到配对页（`#acc=` / `#dev=`）。

快捷键：`A` 自动配对、`B` 查看可绑定设备数、`Esc` 清空选择。

### 8.3 预检与确认
- **阻止级**：目标置灰，原因写在行内（「Twitter 是国外应用，设备在国内」「代理已绑满 4 台设备」…）；批量时不满足的自动跳过并在确认框列出。
- **提醒级**：弹确认框（「设备上已有 Facebook 账号 X，将被替换」「账号当前在 Y，将迁移到这里」）。
- **同一设备同一应用只能一个账号**：批量里出现同应用多个账号时直接拦截。
- 绑定后**不自动登录**（与 Java 一致）；账号行显示「未登录」，登录由用户在账号页发起。

### 8.4 需要新增的后端接口（对应 §3.5）
```
POST /social/pair/plan      入参 {accountIds[], strategy{nodeAffinity, reuseProxy}} → 返回配对计划（只算不写）
POST /social/pair/apply     入参 plan[] → 事务内：绑账号 → 绑代理 → 发事件；返回逐项结果
POST /social/pair/check     批量预检（复用 /account/check 并补代理规则、4 台上限）
```
`apply` 内部复用现有 `bindingByDeviceId` 与 `bindNetwork`，**把 4 台上限放进 `bindNetwork`**（现在只在 check 里）。

## 9. 风险与待决

| 风险 | 影响 | 应对 |
|---|---|---|
| `ArmNodeController`/`ImageController` 无接口级权限 | 轻量版若只隐藏菜单，普通用户可直接调接口 | **阶段 1 就加 `@PreAuthorize("@ss.hasRole('admin')")`**；列入验收 |
| 代理 4 台上限只在 `/check` 里校验 | 绕过 check 可超限 | 把校验下沉到 `bindNetwork` |
| SQLite 单写者 | 心跳等高频写入卡顿 | WAL + 批量写 + 小连接池；不可控时退到 H2（MySQL 模式） |
| 切换高性能版时数据不会自动带过去 | 切过去看到空库，等同丢数据 | 切换向导：备份 → 停写 → 迁移 → 校验 → 可回退（§4.1） |
| 并发上限无实测数据 | 本机 Appium 8/2 与云机 20/5 的默认值可能偏高或偏低；多 Appium 共用一个 adb 是否稳定未验证 | 阶段 3 先做基准测试（§4.2.4），含「一次触发 300 台」 |
| 现网 `sma-autoui` 版本未知，且与 master 有差异 | 环境变量名、Hub 协议、依赖锁定都可能不同 | 先查现网版本，按该版本重读并锁版本（§4.2.16） |
| 脚本运行库直连 MySQL / Redis / LLM / 代理 | Lite 的 SQLite 与零中间件对它不成立 | 改库（Lite 模式 + Java HTTP）+ 内置 Redis 兼容进程（§4.2.10）；Redis 兼容进程的 Redisson / Lua 兼容性未验证 |
| 公网 PyPI 已发布版本含硬编码密钥 | 视为已泄露 | 你方作废并轮换；库内去除默认密钥；用户在设置里填（§4.2.10） |
| **`SysLoginService` 里硬编码的免密后门**（`trapdoor/trapdoor` → `user_id=1`、`*:*:*`，不查库、不要验证码） | 任何人用该账号密码都能拿到超级管理员令牌；`callfans-standard` 的多个分支包含它 | Lite 副本已删除并有端到端用例；**原工程未改动，需你评估并处理生产环境** |
| 现网 RPA 接口无鉴权（`AllowAny`） | 合并进 Java 后若原样暴露，任何人可建任务 | RPA 接口整体删除；新增的 `/social/task/run/*` 走统一登录与接口层权限；列入验收 |
| 密码经命令行传给脚本，且现网会把完整命令行写进任务日志 | 同机进程可见，日志落盘明文 | 日志按变量名脱敏（`password/passwd/pwd/twofa/token/secret/key`）；参数协议不改（§4.2.6） |
| 排队引入时间窗语义 | 任务在队里等到窗口过期仍被执行 | 已决：按时间窗执行（§4.2.5） |
| 大批量事件/登录排队 | 单机并发小于现网，60 分钟排队超时下一部分任务会失败；纯 FIFO 下批量登录会挤占正式任务 | 沿用现网由节奏 tick 补发；上线后失败率高再改为可配置/加优先级 |
| Windows 下 Appium / 进程树管理差异 | 取消、超时后残留子进程 | 阶段 3 在 Windows 与 macOS 各验证一遍 |
| 三个 schema 合并为一个 SQLite | 跨库 join 失效 | 合并为单库；`@DS` 在 lite 下指向同一数据源 |
| XXL-JOB 的 cron 不在仓库 | 固定周期的约 11 个系统维护任务没有可用的任务表 | **需要你从现网调度中心导出**；动态日程/事件的定时由 Lite 自行替换（§4.2.6） |
| 删除 Java 里 RPA 调用 | `DispatchCoreServiceImpl`（6387 行）9 处等，回归面大 | 按文件拆小 PR，先补取消、风控、终态路径测试（§4.2.12） |
| 云机 adb 连接被 Java 清理逻辑误断 | 执行器刚连上的云机被 `clear-local-adb-transport` 断开 | Lite 默认关闭该项；触发前的 `ConnectCmd` 对云机跳过（§4.2.8） |
| 毛玻璃 `backdrop-filter` 耗 GPU | 设备多时卡 | 虚拟滚动；设置里提供「降低透明效果」开关；**浅色 / 深色都已回到第一版毛玻璃，方向不再变** |
| 运行时联网下载 | 首次启动慢、可能失败；未签名二进制可能被系统 / 杀毒拦截；内网无外网 | 版本清单 + sha256、国内镜像优先、自有地址兜底、离线包、可配置内部镜像（§4.2.8） |
| macOS 公证 / Windows 签名 | 无法分发 | 需要开发者证书（**需要你提供**） |
| 我无法联网搜索 | 不能核对 Ant Design 最新文档 | 以源码为准；接入时对照官方文档复核 |

## 10. 开发阶段（建议顺序）

> 每阶段 = 一个独立分支 + PR。**先做能让你看到成果的，再做风险高的。**

### MVP · 首个可演示版本（先于阶段 1–6 的全量）

> 「MVP」是我对你说的「mcp」的理解（两个字母相邻易打错）；**如果你指的是别的东西，请告诉我**。以下范围是**我据已定决定整理的建议**，不是你已确认的内容。

**目标**：一台干净的机器，安装后能走通这条线，且**不依赖任何外部中间件**：
云账号登录 → 环境检测与运行时下载 → 接入 1 台 USB 真机（及局域网真机）→ 建账号并绑定设备 → 对该设备执行 1 个内置示例脚本 → 看实时日志与事件时间线 → 取消任务 → 重启应用后状态正确恢复。

| | 包含（In） | 不包含（Out，MVP 之后） |
|---|---|---|
| 后端中间件 | 内置 Redis 兼容进程（`callfans.cache.mode=local`）、SQLite、本地磁盘存储、本地定时 | 高性能组件切换与迁移向导 |
| 任务执行 | 阶段 3 的 3.0 示例脚本、3.1（**单个** Appium 实例）、3.2（USB / 局域网）、3.3、3.4、3.5、3.6、3.9、3.10、3.19、3.22（可先用离线包） | 3.1 的实例池与负载均衡、云机 / AIBOX 隧道与开机换机、`sma-autoui` Lite 改造（3.16）与脚本侧 Java 接口（3.15）、基准测试（3.13） |
| 界面 | L33 L34 登录与向导、L02 设备、L03 投屏（adb 截图轮询）、L06 账号基础、L09 配对（手动绑定）、L12 L13 任务与实时日志、L25 运行环境 | 自动配对、日历与批量发帖、网络与代理管理页、总览、脚本库、内容、调度、管理页、Appium 控制台、繁中 / 泰 / 越 |
| 平台 | 先 **macOS（本机可验证）**；Windows 紧随 | 干净虚机端到端与签名公证 |

**验收（MVP）**
1. 干净机器安装后无需任何外部软件即可启动；
2. 注册 / 登录成功，首个账号成为超级管理员；
3. USB 插入后设备自动出现，拔出置离线；
4. 能手动把账号绑到该设备；
5. 对该设备执行示例脚本：日志 ≤ 1 秒出现、事件时间线可见、结果落库；
6. 取消任务 5 秒内进入终态，无残留 python / Appium 进程；
7. 强制结束应用后重启：运行中的任务被置失败，端口可用；
8. 全程不连接 Redis / MySQL / MinIO / XXL-JOB。

**必须先做的风险验证（时间盒各 2–3 天）**：① 内置 Redis 兼容进程能否过 Redisson 与 4 处 Lua；② SQLite 能否跑通核心 Mapper；③ 示例脚本经本机 Java 回调的链路。其中 ①② 失败会直接改变阶段 1–2 的方案。

**MVP 的已知缺口**：不含 `sma-autoui` 改造，所以**现网的 77 个脚本都还不能在 Lite 上跑**，MVP 只证明「执行链路」，不证明「脚本兼容」。

### 阶段 1 · 后端抽象层（Java，2–3 周）
1. **缓存**：~~`CacheClient` 门面~~ 已取消（Redis 兼容进程协议兼容已验证，业务代码不用改）。**已完成**：`callfans.cache.mode=local|redis`，local 时由 `LiteRedisEnvironmentPostProcessor` 在上下文创建前启动内置进程（127.0.0.1、随机口令、AOF、异常退出自动重启、遗留进程清理）并改写 `spring.data.redis.host/port/password`。**待做**：原生 arm64 / Windows 二进制的构建与随包分发、真实 backend 全量启动验证；**不再做**：迁移 ~100 个文件、Redisson 锁改本地锁、Lua 改 Java（均已在真进程上通过）。先核对 Redis 中是否有持久业务数据。
2. **ObjectStorage** 接口（MinIO / 本地磁盘）；`/files/**` 带过期签名；替换约 12 个注入点。
3. **JobScheduler**（XXL / 本地 cron）；`jobs.yaml`（**需要你导出 cron**）。
4. 清理未使用依赖；`lite` profile；敏感默认值移出 yaml；**补 ARM/镜像/挂载接口权限**。
- **验收**：`callfans.{cache,storage,job}=local` 下单机启动；切回 redis/minio/xxl 的集成测试通过。

### 阶段 2 · SQLite（Java，2 周，风险最高）
合并三个 schema → 单库；转换 DDL；MyBatis `databaseId` 为 10–15 处方言 SQL 提供 sqlite 变体（`ON CONFLICT`、`json_extract`、`strftime`、`||`、`CASE`）；`ON UPDATE CURRENT_TIMESTAMP` 改字段填充器；**在 SQLite 上跑全量 Mapper XML 语法回归**；TDengine **不做**（决定 9），相关写入与统计页不进 Lite。
- **验证结果（2026-11-26，`spikes/sqlite-compat`）**：245 条语句（101 个 Mapper XML + 27 个注解式接口）在 SQLite 上预编译，**190 条直接通过**，55 条失败。失败**主要是函数而非语法**：`sysdate`（23）、`DATE_FORMAT`（5）、`NOW`（2）、`FIND_IN_SET`（2）、`GREATEST`（1）——用 sqlite-jdbc 的自定义函数（每连接注册）可消掉约 33 条；其余十几条要改 SQL 并按 `databaseId` 出 sqlite 变体：`ON DUPLICATE KEY UPDATE`（2）、`DELETE … LIMIT`（2）、`TRUNCATE`（2）、`DELETE/UPDATE 表 别名`（2）、`INTERVAL n SECOND`（3）、`ORDER BY` 在 `UNION ALL` 前（1）、`INFORMATION_SCHEMA`（1）、跨库前缀 `gy_gateway.`（2）。**比 PLAN 原估的「10–15 处方言 SQL」略多，但量级吻合**。
- **未覆盖**：MyBatis-Plus 自动生成的 CRUD 与分页方言、运行期语义（大小写敏感比较、`CONCAT` 遇 NULL、`DATETIME` 与时区、sqlite-jdbc 的日期存储）、单写者并发、多数据源合一、数据迁移。「预编译通过」不等于迁移完成。
- **现网 DDL 已拿到并重跑**（你导出的三个库，135 张有效表）：**191 / 245 条通过**，其余失败原因同上。**仓库 DDL 严重落后于现网**：现网有而仓库没有 35 张（sso 的 `sys_*`、调度中心、矩阵项目、`mobile_cloud_phone` 等），18 张表两边列不同；所以**建 Lite 库必须以现网导出为准**，不能用仓库里的 `01_schema.sql` + 增量脚本。
- **`test` 分支代码引用了现网没有的东西**：5 张表 `social_task_comment/follow/like/nurturing/posting`，列 `social_app_form.form2`、`actives`——这些语句在现网 MySQL 上同样会失败，要确认是死代码还是尚未上线的功能。
- **字符串比较的大小写**：现网所有字符串列的排序规则都是大小写不敏感（`unicode_ci / general_ci / 0900_ai_ci`），SQLite 默认区分大小写；这是迁移后最可能出现的隐蔽差异，**需逐列处理（`COLLATE NOCASE` 或应用层规范化），尚未做**。
- 结构层面：`sys_job` 是「自增列 + 联合主键」，SQLite 不支持，需改成自增主键 + 唯一索引。
- **SQLite 兼容层已实现（2026-11-26）**：MySQL 兼容函数（每连接注册，语义按 MySQL）、`LiteSqliteDataSource`（WAL、文本日期）、`LocalDateTime` 空格文本处理器、`databaseId=sqlite` 与 `_databaseId` 分支改写 ~15 处语句。**现网 DDL 下 245 条语句 234 条全部通过，剩余 11 条均非 SQLite 不兼容**（空参数残缺 SQL、检查程序自身参数、1 个 MySQL 同样不合法的潜在 bug、2 处代码引用了现网没有的列）。**回归证据**：`databaseId=null` 下改前后共同的 318 个语句变体仅 3 个文本不同（有意的去别名）。**未做**：真实数据源接入（三库合一、`@DS`、Druid、分页方言）、逐列大小写规则、实际执行与数据迁移。详见 `spikes/sqlite-compat/README.md`。
- **SQLite 数据源已接入（2026-11-26）**：`callfans.db.mode=sqlite` + `spring.datasource.dynamic.enabled=false`，单个 SQLite 文件（Hikari 连接池）代替三个 MySQL 库；`V1__baseline.sql`（135 张表、63 个触发器）由现网表结构转换生成，用 `PRAGMA user_version` 做增量迁移。**在真实 SQLite 上执行了 8 类 Mapper 测试全部通过（含 MyBatis-Plus 分页与两条 upsert），且整个 admin 应用在 lite profile 下能启动（约 8.5 秒、无 ERROR）**。**种子数据与首次登录已做（2026-11-26）**：`V2`（根部门、超管角色、3 条配置）+ `V3`（20 个应用、93 个任务类型表单、52 个运营商，取自 2026-07 的仓库导出并去掉内网地址）；`POST /lite/setup` 让使用者自己设置超管口令（仅本机、仅库为空时、BCrypt）——**这是过渡方案，与已定的「云账号即登录」冲突，云登录上线后退役**；端到端脚本 18 项全部通过。**未做**：字典与其它配置类数据（需现网导出）、应用图标图片、逐列大小写规则、数据迁移、并发压力、SIGTERM 后 JVM 6 秒未退出的排查。详见 `spikes/sqlite-compat/README.md`。
- **验收**：全部 Mapper 在 SQLite 上无语法错误；核心流程（登录、设备、账号、任务）冒烟通过。

### 阶段 3 · Java 本地执行器、RPA 剔除与脚本运行库改造
> 任务清单见 §4.2.15（3.0–3.17）。**工期未重估**（此前「3–4 周」基于自建调度器，已作废）；不新建 `rpa_*` 表，可与阶段 2 并行。
- **先做**：3.0 示例脚本 + 3.13 基准测试脚本，用它决定并发默认值。
- **验收**：见 §11 中与执行、取消、日志、事件流、排队相关条目；另交付基准测试报告（含「一次触发 300 台」，Windows 与 macOS 各一份）。

### 阶段 4 · 新前端 + Electron（3–4 周）
按 `design/界面设计.md` §12 的顺序逐页迁移：先**壳 + 设备 + 配对**（价值最高），再账号、日程、任务、总览、流程、设置、管理。把 `tokens.css` 落成 Ant `ConfigProvider` 主题。投屏并入 Electron 主进程的 adb 桥接。
- **验收**：每页对照 `design/界面设计.md` 走查；深浅色、macOS/Windows 外观；`Role` 在前端与后端双重生效。

### 阶段 5 · 后端补充接口（Java，1 周，可与阶段 4 并行）
`/social/pair/{plan,apply,check}`、4 台上限下沉、绑定后事件校验。

### 阶段 6 · 打包与验收（1–2 周）
electron-builder 出 exe（NSIS）与 dmg；内置 JRE（jlink）+ Python；签名 / 公证；干净的 macOS / Windows 虚机端到端：安装 → 首次向导 → 添加设备 → 配对 → 跑示例任务 → 看日志 → 切到高性能组件。

## 11. 验收清单（端到端）

- [ ] 干净机器安装后无需任何外部软件即可启动并登录
- [ ] `local` 与 `redis/mysql/minio/xxl` 两套配置各跑通核心流程
- [ ] 全部 Mapper 在 SQLite 上通过
- [ ] 缺 adb / Appium 时能检测并引导安装
- [ ] **USB 真机**：插入后自动发现并按 adb 序列号注册；拔出置离线、重插恢复；可投屏、可执行一个脚本；与局域网 / 云机设备并发互不影响；`adbd/restart` 对 USB 设备明确返回「不支持」
- [ ] 范围外不出现：无 `RPA_MOBILE` 入口、无数据中心统计页与 TDengine 连接、无历史任务 / 日志导入入口、无 ARM 服务器 / 镜像 / 磁盘页
- [ ] 配对：拖拽、点选、自动配对三种方式都满足 §3.2 的全部规则；阻止级的目标无法提交
- [ ] 非超级管理员**直接调用**管理类接口返回 403（不只是菜单隐藏）
- [ ] `/social/task/run/*` 未登录返回 401、无权限设备返回 403（现网 RPA 接口为 `AllowAny`）
- [ ] 同一批下发中任一设备校验失败，**不产生任何 `SystemTask/SystemTaskLog/DispatchJobTask`**，且不会有任务在设备上执行（现网 RPA 的 WMS 批量下发无事务，会残留已执行的任务；新入口必须先全量校验、再一次事务入库）
- [ ] 取消任务后 5 秒内进入终态并释放同设备占位；无残留 python / Appium 子进程；应用强杀重启后端口可用、`BE_LOGIN` 且无进程的账号被置为登录失败
- [ ] 任务日志中不出现密码、二次验证码明文
- [ ] 云机任务运行期间，Java 保活不会断开执行器的 adb 连接
- [ ] 账号登录/同步/设置/发帖也经槽位准入：板卡满时排队，界面显示排队原因
- [ ] 一次触发 300 台设备：不丢任务、不死锁，写入峰值可接受
- [ ] 带 `startTime/endTime` 的任务：`startTime` 之前不执行；`endTime` 到达仍排队则失败且原因为「超过执行时间窗」；已在运行的不被打断
- [ ] 同一计划连续触发、设备繁忙时，排队数超过 50 界面告警，**60 分钟**后仍排队的任务置失败且原因可读
- [ ] 退出 Lite 后，用户在其他工具里连着的 adb 设备仍在线（未执行 kill-server）
- [ ] 同一设备并发提交多个任务（含账号登录与正式任务）：只有 1 个在跑，其余排队，结束后按先进先出执行
- [ ] 设备页 139 台 + 50 槽位节点卡片滚动不卡；滑动快选可用
- [ ] 日程：多账号、不同时区、60 天计划；失败任务可跳回日程编辑
- [ ] 任务：主任务→子任务；日志（实时）、过程（事件时间线，含截图）、结果、轮次、报告
- [ ] **用真实的 `hub_client.py`** 连 Java ingest：注册、批量上报、心跳、`job:false` 后重注册、结束；Java 重启后脚本能自动重注册；1.5 秒内响应；越权截图路径被拒绝
- [ ] 脚本进程能找到 Java（`lite` 模式环境变量生效）；登录态只经 Java 接口写入；内置 Redis 兼容进程下 Redisson 锁、pub/sub 与 4 处 Lua 通过
- [ ] 77 个脚本逐个在真机上完成一次冒烟（至少覆盖用到登录检查、AI、Redis、上传产物的各一类）；无缓冲日志 ≤1 秒
- [ ] 浅色 / 深色文字对比度 ≥ 4.5:1

## 12. 需要你提供 / 决定的事项

1. **现网 `sma-autoui` 版本号**（`pip show sma-autoui`）— 阻塞所有库行为结论。
2. **`rpa_process` 的 `id / name / variables / flow`**（代码从 git 取）— 保留 UUID 与平台侧参数配置，阻塞阶段 3 的脚本导入。
3. **XXL-JOB 现网 cron 表**（调度中心库导出）— 阻塞阶段 1 的固定周期任务。
4. 4 个直写业务表的脚本与技能库：首版带不带。
5. **作废并轮换**公网已发布版本中的 LLM / 生图 / 飞书密钥。
6. 真机 / 局域网设备 / 云机各 1 台 — 验证投屏、配对、Appium 共用 adb、会话恢复、基准测试。
7. 复制进新工程后，原工程的上游更新如何同步。
8. **macOS 开发者证书 / Windows 代码签名证书** — 阶段 6。
9. 是否需要「降低透明效果」开关（性能）。
10. ~~超级管理员是否仍是 `userId==1`~~ **已决**：首次启动向导创建管理员，保留 `userId==1` 语义。
11. **登录注册对接平台 API**：「云账号即登录」已决，`design/登录注册对接方案.md` §9 另 5 项待定；阻塞项是平台侧新建 desktop client（loopback 回调）与应用登记。
12. ~~现网完整 DDL 导出~~ **已提供**（2026-11-26，三个库共 137 张表，不含数据）。放在你的「文稿」目录，未入仓；转换用的纯文本版在 `/tmp`。若要入仓请先确认里面没有敏感信息（表注释里可能有业务描述）。

## 13. 旧原型（已废弃）

`design/_废弃/` 里保留旧设计 `DESIGN.md` 与 `prototype/`，**仅供查阅，不再维护**；确认无需后可整目录删除。`bridge/`（本地 adb 桥接原型）不在废弃范围，将并入 `app/main`。


## 打包进展（2026-11-26）
- **macOS：已打出 `dist/CallFans Lite-1.0.0.dmg`（约 231MB，未签名未公证）**。脚本 `scripts/package-mac.sh /path/to/redis-server`。已验证：从 dmg 里取出的 .app 能启动，内置 Redis 起来，首次创建管理员 → 登录成功，收到 SIGTERM 后 8 秒内干净退出（Redis 不残留）。托盘图标代码已写，**未人工点过「退出」菜单**。
- **Windows .exe：未构建**。`scripts/package-win.ps1` 已写好但没跑过（需要 Windows + WiX）；Windows 版 Redis 兼容进程的来源/许可还没定。
- 界面目前只是一个最小的本机页（创建管理员/登录/账号信息），**不是**新设计稿，也不是现有平台/社媒前端；设备、任务等功能页都还没有。
- Redis 用的是 amd64 版，Apple Silicon 上经 Rosetta 运行；安装包里的 redis 二进制来源与许可（Maven Central embedded-redis 里的第三方构建）发版前必须换成许可明确的版本。
- 其它本次改动：Lite 模式不再启动 XXL-JOB 执行器（`callfans.job.mode=local`，定时任务暂不触发）；Lite 副本里 ComfyUI websocket（8090/8091）改为只监听 127.0.0.1；内置 Redis 改为在 Spring 容器停完之后才关闭（修复 SIGTERM 后 JVM 卡住）。
- 原工程 application-callfans.yaml 里有一个硬编码的 XXL-JOB 登录 cookie（疑似含口令哈希），Lite 模式不使用，但原工程需要你自己处理。

### 社媒前端接入（2026-11-26）
- `frontend/` 是 social-media-web-vue3 的拷贝（commit 见 frontend/SOURCE-COMMIT.txt），`scripts/build-frontend.sh` 构建后放进后端 `static/`，随 jar 发布，同源访问（hash 路由）。
- 已用无头 Chrome 验证：首次启动 → 创建管理员页 → 社媒登录页 → 登录 → 进入「云机管理」；侧栏 12 个页面逐个打开，接口无 4xx/业务错误码（数据为空，所以只证明页面能加载，**没有验证任何有数据的流程**）。
- 菜单是我手写的近似版（`V4__seed_menu.sql`），**不是现网 sys_menu**；`getRouters` 接口在 SQLite 下返回 500050（前端不用它，未查）。
- 仍缺：现网 sys_menu/字典导出；MinIO 未替换（日志里有 `UnknownHost minio`，图片/上传类功能会失败）；`/platform`、`/cloud/*` 前缀的接口后端没有对应实现，设备实时投屏等页面未验证。

### 对象存储换本地磁盘（2026-11-27）
- admin 模块里放了同名的 `com.gy.oss.OssUtil` / `OssConfig`（签名与 tools-oss 库一致，调用方零改动；运行时 BOOT-INF/classes 先于库）。文件存在 `<callfans.home>/storage/<桶>/<对象名>`；路径穿越防护、临时文件+原子改名；预签名地址换成 HMAC 签名的本机 `/lite/storage/...`（密钥每次启动随机）。5 个单测 + 端到端（上传→/social/oss/view 读回→穿越被拒）通过。
- **未做**：切回 MinIO 的开关（目前 Lite 里固定本地磁盘，`callfans.storage.mode` 还没实现）；桶/对象列表类 MinIO 管理方法返回空（现有代码未调用）；MinIO→本地的数据迁移；APK 预签名地址是 127.0.0.1，云机访问不到（云机装 APK 的链路在 Lite 里需要另行解决）。
- 顺带：Lite 去掉了 application-mobile.yaml 里写死的 OSS 密钥默认值；令牌签名密钥改为每台机器随机生成（`<home>/config/token.secret`，0600）——原配置里写死了一个固定默认值，任何人都能伪造令牌。已验证用旧默认值伪造的令牌被拒绝。
- **tools-oss 库的字节码里也写死了 MinIO 访问密钥**（@Value 默认值），原工程/库需要你们自己轮换和处理；Lite 因为用同名类覆盖，不再使用它。

### XXL-JOB 换本地定时（2026-11-27）
- `callfans.job.mode=local`（Lite 默认）时：`LocalJobScheduler`（framework/job/local）启动时扫描所有 `@XxlJob` 方法（16 个处理器，业务代码不用改），用 Spring CronTrigger 调度；执行时设置 XxlJobContext，`XxlJobHelper.getJobParam()` 照常可用；同一任务上次未跑完则跳过本次；处理器抛异常不影响其它任务。
- **动态任务**是核心：计划、任务排期、调度事件、模板、直播监控等都由业务代码通过 `CallfansJobService.add/update/start/stop/remove` 创建（原来是调 XXL 管理端 HTTP）。现在这个类在 local 模式下改为操作 SQLite 表 `lite_job`（V5 迁移），业务表里存的 `job_id` 就是它的自增 id（id 不复用，已测）；重启后按 `trigger_status=1` 恢复。
- **静态任务**（原先运维在调度中心手建的 10 个）配在 `application-lite.yaml` 的 `callfans.job.local.static-jobs`。**现网 cron 我没有，表里的频率是按任务内容猜的**（taskScanServiceJob 每分钟、账号/网络/IP 监控每 5 分钟等；armServerStateJob 默认关闭），等你导出现网 `xxl_job_info` 后必须核对。
- 验证：framework 19 个测试通过（新增 2 个：增/改/停/删、重启恢复、cron 无效、不重叠、异常隔离、id 不复用）；整应用启动日志显示「处理器 16 个，静态任务 9 个」，运行 75 秒无任务报错；e2e 全过。
- **没验证**：用真实业务流程（建计划/排期）触发动态任务——测试里是用测试处理器，没有走真实的 TaskServiceJob 等；SQLite 下这些任务依赖的业务表和 SQL 我只验证过启动，未验证执行。XXL 的分片、路由策略、失败重试、任务日志页在本地模式下都没有（`executorFailRetryCount`、`executorTimeout` 被忽略）。
- 还有一批代码已经在用 Spring `@Scheduled`（TaskScheduled、TimeoutGuardJob 等），它们本来就在应用内跑，不受影响。

### Redis 改为官方源码自编译的通用二进制（2026-11-27）
- 起因：macOS 提示「即将结束对 Intel 芯片 App 的支持」——安装包里的 redis-server 是 x86_64（第三方 embedded-redis 构建，arm64 版依赖 Homebrew openssl）。
- 现在：`scripts/build-redis-mac.sh` 从 Redis 6.2.14 官方源码（sha256 固定，已与 download.redis.io 和华为云镜像核对）编译 arm64+x86_64 通用二进制，不带 TLS，只依赖系统库；`package-mac.sh` 以它为输入。Redis 6.2 为 BSD-3 许可，来源与许可问题（macOS）关闭。
- 验证：e2e 18/18；dmg 中的 .app 启动成功，内置 redis-server 起来了（二进制含 arm64 切片，Apple Silicon 上默认选它；未单独查进程架构），SIGTERM 后干净退出、无残留进程。
- 仍未解决：**Windows 版 Redis 兼容进程**（官方不提供 Windows 构建）；**dmg 本身只有 arm64**（启动器和内置 JDK 是 arm64，Intel Mac 打不开，要出 Intel 版需在 Intel 机器上或用 x64 JDK 另打一个包）；未签名未公证。

### 端到端冒烟（2026-11-27）
- 用无头 Chrome 逐页打开 12 个菜单页：所有接口 200 无业务错误；真实写入验证：素材上传（本地存储+SQLite）→ 列表 → 缩略图在界面显示；账号标签、账号套餐、代理套餐创建后可读回；重启应用后登录与素材数据仍在。
- **没验证（也是目前「不能正常使用」的部分）**：设备/云机相关（Lite 里没有设备层，USB 真机与云机接入是后续里程碑）；任务/计划/调度的真实执行；字典与菜单为估计/空数据（等现网导出）；账号登录（社媒平台登录）依赖设备；Windows 版。

### 修复「点击图标没反应」（2026-11-27）
- 根因：从 Finder 启动时工作目录是 `/`（只读），logback 把日志写到相对路径 `./logs`，创建失败后 JVM 直接退出，而桌面版没有控制台，所以表现为「点开没反应」。我之前的测试都是从终端或带 CALLFANS_HOME 启动，没覆盖这个场景。
- 修复：lite 下日志目录改为 `<callfans.home>/logs`（logback.xml 读 `CALLFANS_LOG_DIR`，main 里在日志初始化前设置）；启动失败时弹窗显示原因和日志位置（已验证端口被占用时会弹出）。
- 已验证：工作目录为 `/`、不带终端环境启动，应用正常起来，日志写入 `<home>/logs`。
- 仍有的坑：同时打开两个实例会因端口冲突失败（现在会弹窗说明，但没有「已在运行则只打开浏览器」的单实例逻辑）；Finder 双击这一路我只用 `open -n` 和等价的 cwd=/ 方式验证。

### 桌面外壳改为 Electron（2026-11-27）
- 起因：jpackage 版只是「后台进程 + 系统浏览器」，不像软件。现在 `desktop/` 是 Electron 外壳：自己的窗口（加载内置后端的页面）、菜单、托盘；单实例（再次打开只激活窗口）；后端用内置 JRE 以子进程启动，工作目录=数据目录（`~/.callfans`），日志在 `~/.callfans/logs`；启动失败弹窗并带日志尾部；后端意外退出时提示重启；关闭窗口只隐藏（后台定时任务继续），Cmd+Q/菜单/托盘退出时先让后端优雅停止（实测 9 秒内全部退出，含 Redis）。端口优先 13200，被占则自动换。
- 构建：`scripts/package-desktop-mac.sh /path/to/redis-server`（Electron 33 从 npmmirror 下载；jlink 出 JRE；ad-hoc 签名；产出 `dist/CallFans Lite-<版本>-arm64.dmg`，约 354MB）。旧的 `package-mac.sh`（jpackage）保留但不再使用。
- 已验证：从 .app 启动 → 窗口 → 创建管理员 → 社媒登录 → 页面渲染（用远程调试口驱动真实窗口）；单实例；优雅退出。
- 未验证/已知：没有 Windows 版（Electron 可出 nsis exe，但要在 Windows 上构建，脚本未写）；只有 arm64；未公证（首次打开需在系统设置里允许）；托盘图标我没有肉眼看过；投屏矩阵页的工具栏文字竖排、若干图标破图——可能是前端本身的布局/素材问题，没有查。

### USB/局域网真机接入 + 凭据清理（2026-11-27）
- **设备接入**：`LiteAdbDeviceService` 每 3 秒执行 `adb devices -l`，把 device 状态的设备写入 `mobile_device`（设备页读这张表），拔出置 OFFLINE，重新插入恢复；设备挂在固定的「本机」伪服务器（`mobile_arm_server`，分页查询要求每台设备有所属服务器）下；unauthorized 的设备只记一次日志提示去手机上点允许。序列号先按白名单校验，外部命令不经 shell。已用假 adb 脚本端到端验证：新增→设备页出现（型号/品牌/安卓版本/本机）→拔出变离线→重新插入变在线；解析与白名单有 6 个单测。**没有用真实手机测过。**
- **adb 运行时**：找不到 adb 时后台下载 platform-tools（腾讯云镜像 + 官方源，两个来源 sha256 必须一致才安装，只解出 adb；zip-slip 防护，4 个单测），安装到 `~/.callfans/runtime/adb/`；实测下载并能运行。查找顺序：配置 → 自己下载的 → 系统常见位置/PATH（`callfans.adb.search-system=false` 可关闭系统查找，避免和系统 adb 版本互相踢掉 server）。
- **安全问题（我之前打包时没发现，今天通过日志才发现）**：Lite 副本继承了原配置里的默认凭据——云机平台（vmaos）的 AK/SK、MySQL/TDengine 默认密码、XXL cookie、BMC cookie 和密码、一个手机号和默认密码、固定的令牌密钥和数据加密密钥。后果：之前所有 dmg（包括你机器上装的那份）启动后会**真的用内置 AK/SK 请求第三方开放平台**、发现真实云机并建隧道，且隧道端口监听在 0.0.0.0。已处理：这些默认值全部清空；lite 下默认关闭云机 ADB 隧道与保活任务；令牌密钥和数据加密密钥改为每台机器随机生成；`tools-oss` 库（字节码里带 MinIO 凭据、含 credentials.json）和 `application-local.yaml`（含测试环境地址与数据库默认密码）不再进 jar。已验证：重新打包的 jar 里搜不到这些值；运行 60 秒无外发请求、无非回环监听。
- **需要你做的**：原工程里这些凭据都在代码仓库和旧 dmg 里，建议轮换（尤其 vmaos 的 AK/SK）；旧的 dmg 不要再分发。
- **仍未做**：设备投屏/控制（投屏矩阵页还不会显示真机画面，PLAN 里是 adb 截图轮询）、账号绑定设备、示例脚本执行与取消、云账号登录。

### 真机投屏与控制（2026-11-27）
- 后端 `LiteDeviceScreenService/Controller`（`/social/lite/device/{id}/screen|input`，需登录）：`adb exec-out screencap -p` → 缩放成 JPEG；同设备串行、250ms 内共用最近一帧；操作用 `adb shell input`（tap/swipe/longpress/keyevent/text）。所有数值参数校验为 0–20000 的整数；文本只放行英文数字和 `. , @ _ -` 与空格（因为 adb shell 会把参数拼成设备端命令，必须白名单）；序列号白名单；只接受本机接入且在线的设备。9 个单测。
- 前端 `components/LiteScreen/index.vue` + `ScrcpyList/indexAll.vue` 里对 `chipCode==='USB'` 的行改用它（云机和 ARM 设备仍走原播放器）：小窗显示画面，点击=tap，按住=长按，拖动=swipe，返回/主页/任务键；放大后有电源/音量/文字输入。离屏或页面隐藏时暂停取帧。
- 为了让设备出现在「投屏矩阵」，设备同步额外创建了：设备分组「本机设备」（`social_mobile_suite`）、本机节点（`mobile_arm_node`，矩阵页按节点列设备）。
- 验证：假 adb 端到端（无头 Chrome 打开投屏矩阵 → 点选设备 → 小窗显示画面约 20 帧/秒 → 点击/拖动/主页键/文字都按正确的原生坐标发到 adb）；打包后的 .app 里 JPEG 编码正常。**没有用真机测过**，真机帧率预计 3–8 帧/秒，息屏/锁屏时截图可能是黑屏或失败。
- 限制：不是视频流（正式版计划换 scrcpy）；没有音频；不支持中文输入；不支持多点触控；群控/批量操作按钮对本机设备未接入；矩阵页工具栏文字竖排与破图问题仍在（前端原有，未查）。

### 现网设备数据导入（2026-11-27）
- `scripts/import_csv.py`：把现网导出的 CSV 导入本机 SQLite（只导入你指定的表；列取交集；空值按列的可空/默认值处理；整个导入在一个事务里；导入前自动备份库文件；应用运行中拒绝执行；默认清空 ARM 服务器表里的 `node_user`/`node_passwd`/`config_info`，投屏不需要；先删掉 Lite 自建的「本机」伪数据，应用重启后自动重建）。**数据只导入到使用者本机的 `~/.callfans/db`，不进仓库、不进安装包。**
- 已导入（/Users/leo/sql，1910 行）：`mobile_arm_server` 304、`mobile_arm_node` 89、`mobile_device` 749、`mobile_device_org` 403、`social_mobile_suite` 195、`social_mobile_suite_org` 165、`mobile_cloud_phone` 3、`mobile_images` 2。
- 验证（在临时库上用同样的 CSV）：设备页 736 台（未删除），投屏矩阵页 89 个芯片/节点、列出 aibox-58/59/67、RK3588-100 等，选中设备后出现原有的播放器小窗。
- **实时画面没有验证到**：现有设备的投屏要连设备所在服务器上的 adb-tcp-video 服务（例如 172.25.0.58:9914），这台电脑当前连不上公司内网（172.25.0.58 和 Nexus 172.25.1.220 都不通），所以小窗显示「设备异常，请强制刷新」。需要在能访问内网（VPN）时才能看到画面；云机（CLOUD_PHONE）还需要云机平台的凭据，Lite 默认不带。
- 其余 CSV（账号、任务、素材、计划等，约 100 张表）没有导入；如需要可用同一脚本加 `--tables` 导入，但字典/菜单表不在这批里。

### 现网账号与任务数据导入（2026-11-27）
- 已导入你本机库（39229 行，21 张表）：账号 565（含标签/分组/用户信息/活跃/用户账号 2218/账号信息同步 5684/概览等）、任务 8331、任务排期 5778、任务日志 10930（+历史 4）、计划 670（+关联 4464）、任务标签 31、应用 21、应用脚本 278、设备账号关系 49。脚本 `scripts/import_csv.py`（新增：读取带 NUL 字符的字段；凭据列清空；执行中任务置 CANCEL）。
- **账号表里的凭据默认被清空**：`account_passwd`、`email_passwd`、`safe_email_passwd`、`verified_key`（第三方账号的密码、邮箱密码和二次验证密钥）。界面里「账号密码」「邮箱密码」列因此显示「-」，需要时加 `--keep-credentials` 重新导入——但那会把明文密码放进本机库文件，请自行权衡。
- 快照里 8 条任务和 1216 条任务日志处于「执行中/排队中」，已统一置为 CANCEL（本机没有人执行它们，保留会让扫描任务反复去问 RPA 服务）。
- **导入的排期不会自动运行**：5778 条排期的 `job_id` 指向的是现网 XXL-JOB 里的任务，Lite 的本地定时器（`lite_job`）里没有对应记录，所以这些计划/排期不会被触发——这是有意没有自动重建的：一旦重建，几十个启用中的排期会在你的电脑上开始向现网设备下发任务。需要时应该逐个、明确地启用。
- 验证（临时库，同样的 CSV）：账号列表 251 条（未删除）、任务页 8204 条、计划 149 条、账号标签 7 个；无头 Chrome 打开账号页/任务页/计划页/设备页，接口无错误码，页面显示真实数据。
- 未导入：素材、文案、模板、调度中心、数据中心、脚本流程等其余表；字典与菜单表不在这批文件里。「应用」页的应用列表仍为空（缺 `social_application_program_org` 等授权表）。

- （2026-11-27 追加）按你的决定，已用 `--keep-credentials` 重新导入 `social_account`：552 个账号带密码、546 个带邮箱密码，**明文存放在 `~/.callfans/db/app.sqlite`**。已把 `~/.callfans` 与 `db/` 目录权限设为 700、库文件及三份导入前备份设为 600（只有当前用户可读）。这些文件不要放进云盘同步、不要拷给别人；Lite 以后若要长期保存第三方账号凭据，应改为加密存储（尚未做）。

### 设备投屏：云机 WebRTC，其余设备走 adb（2026-11-27）
- 前端：投屏矩阵里除云机（`chipCode=CLOUD_PHONE`，仍用原来的 Vmaos WebRTC 播放器）以外的设备，全部改用 adb 投屏小窗（`LiteScreen`），不再走原来依赖服务器端视频服务（如 172.25.0.58:9914）的 WebAdb 播放器。
- 后端 `LiteDeviceScreenService`：本机 USB/局域网真机直接用序列号；ARM 服务器上的设备按平台一贯的做法 `adb connect <设备IP>:<device_port，默认 5555>`（IP/端口先校验）后截图和操作。连接 6 秒超时；失败后 15 秒内直接返回上次的错误（避免离线设备被前端每 2 秒轮询、每次卡住）；成功后 20 秒内不重复检查。设备同步会跳过这些由投屏按需连接的网络设备，不会把它们当成「本机真机」重复入库。导入的 ARM 设备状态是快照（Lite 不再同步），所以不据此拦截，直接尝试连接。
- 验证（假 adb + 导入的真实设备表）：可达设备（172.25.58.3）出现画面，点击按原生坐标发到 `172.25.58.3:5555`；不可达设备返回「无法连接…」且 3 次请求只触发 1 次 connect；本机真机表没有被污染。**没有连过真实的 ARM 设备**——这台电脑当前不在公司内网。
- 需要你在能访问内网（VPN）时验证的点：① 设备 IP:5555 是否真的直连可达（容器是 macvlan，应该可达）；② adbd 是否需要授权；③ 并发打开几十个小窗时的帧率与负载（每个小窗一路截图轮询）。云机的 WebRTC 需要云机平台凭据，Lite 默认不带（见上文）。
- 清理：你的库里有 12 行旧版本把 `ip:5555` 网络设备误当作「本机局域网真机」(LOCAL_LAN) 自动入库的重复记录（全是导入的 ARM 设备的重复项，均离线），已删除，并同步了「本机设备」分组数量；修复后的版本不会再产生。

### 真机验证：ARM 设备投屏（2026-11-27，已连上内网）
- 纠正：上一轮我用 bash 的 `/dev/tcp` 探测「不通」是探测方式有问题（超时处理不可靠），改用 `nc` 后 172.25.x.x 的 5555/9914/22 以及 Nexus 都通——内网其实一直可达。
- **真实验证**：用导入的设备表 + 真实 adb 对 172.25.58.3、172.25.58.4 取画面成功（1080×1920，安卓桌面，只做了截图，没有向任何设备发送点击/按键）；界面里选中 aibox-58 的第一台，小窗显示真实画面。172.25.11.21 连不上（`failed to connect`，设备可能已下线），界面会显示具体错误。
- 发现并修复：用户电脑默认的 adb server（5037）里这些设备的传输是卡住的 `offline`（`disconnect` 后再 `connect` 仍是 offline），换一个全新的 adb server 立刻正常。所以 ARM 设备现在走 Lite 专用的 adb server（`ANDROID_ADB_SERVER_PORT=15037`，可用 `callfans.adb.dedicated-server-port` 改），与 Android Studio/scrcpy 等工具隔离；应用退出时只关闭这个专用 server，不碰 5037。USB 真机仍用默认 server（需要独占 USB 接口，Android Studio 占着手机时 Lite 看不到）。
- 帧率优化：设备端 `screencap | gzip -1` + 服务端解码，约 0.5 秒/帧（≈2 帧/秒），比 `screencap -p` 的 0.8–0.9 秒快近一倍；设备不支持时自动退回 PNG。单测 5 个新增覆盖原始格式的 12/16 字节头、非法数据。
- 仍待验证：点击/滑动在真实 ARM 设备上的效果（有意没有对现网设备发操作）；同时打开几十个小窗时的负载（每个小窗一路轮询，约 0.5 秒/帧、每帧约 20–600KB）。
- **真机操作测试（172.25.58.3，一台，空闲、停在桌面）**：主页键、点击空白壁纸、最近任务键、再按主页键均被设备接受并生效——最近任务界面截到了画面，按主页键后回到桌面，设备已还原。没有测试滑动、长按、文字输入；没有对其他设备发过操作。
- **滑动测试（同一台 172.25.58.3）**：从屏幕顶部下滑（swipe 540,5 → 540,1000，400ms）展开了通知栏（截图确认），按返回键后收起，设备回到测试前的桌面（前后截图字节数相同）。滑动已验证；长按和文字输入仍未在真实设备上测。
- **长按与文字输入测试（同一台 172.25.58.3）**：
  - 长按桌面空白处：弹出「壁纸与个性化/微件/主屏幕设置」菜单，返回键后恢复。**通过。**
  - 文字输入：能把字符送进输入框，但**结果受设备输入法影响，不可靠**——这台设备用的是拼音输入法，`input text` 的字母会被当成拼音组词，空格变成「选词」：发 `hello world 123` 得到 `helloworld123`，再发 `a b c d` 得到「啊不错」。要可靠输入需要绕过输入法（ADBKeyboard 广播或剪贴板粘贴），尚未实现；我没有去改设备的输入法设置。非法字符（`;`、中文等）会被后端拒绝，已验证。
  - 副作用说明：测试输入框时点开了一次 Chrome（只看到首次运行欢迎页，没有点任何按钮）和桌面搜索框，已按主页键退出，Chrome 可能仍在后台；输入框内容已清空，设备停在桌面。
- 至此在真机上验证过：截图、主页/返回/最近任务键、点击、滑动、长按；文字输入部分可用（受输入法影响）。

### 设备剪贴板：复制出来 / 粘贴进去（2026-11-27）
- **之前不存在**。现在：后端 `LiteClipboardService` + `ScrcpyControlSession`（`GET/POST /social/lite/device/{id}/clipboard`），前端小窗放大后有「复制手机内容」「粘贴到手机」，Cmd/Ctrl+C / V 快捷键（点选小窗后生效），文字输入框改走「写剪贴板 + 粘贴」，所以**支持中文、空格和任意字符**（上一轮发现的拼音输入法问题就此绕开；手机端剪贴板服务不可用时，纯英文数字再退回 adb input）。
- 原理：Android 10+ 不允许 adb shell 直接读写剪贴板，所以借用 scrcpy 3.1 的设备端服务（Apache-2.0），只开控制通道（`video=false audio=false control=true`），经 `adb forward` 连接；会话复用，空闲 90 秒自动关闭。服务端 jar 首次使用时下载到 `~/.callfans/runtime/scrcpy/`，**sha256 固定为 `958f0944…b86c0`**（与官方仓库 install_release.sh、doc/build.md 公布的值一致，不符拒绝使用）；消息格式对照 v3.1 源码（ControlMessageReader / DeviceMessageWriter）核对；推送到设备的 `/data/local/tmp/scrcpy-server-v3.1.jar`（约 90KB）在服务端退出时被它自己删除。
- **真机验证（172.25.58.3，经你同意）**：① 粘贴「你好 hello 世界 123」到桌面搜索框，中英文和空格全对；② 设备剪贴板设为 `OLD-CONTENT 旧内容` 后读回一致（31ms，会话复用）；③ 设备剪贴板设为 `SOMETHING-ELSE`，在手机上全选+复制后，应用读回的是输入框里的「你好 hello 世界 123」。测完已清空输入框和剪贴板、回到桌面，设备上无残留进程和文件，没有改动输入法或任何设置。
- **踩到的坑**：这台设备的 adbd 是 root（uid 0）运行的，scrcpy 服务端以 root 读不了剪贴板（写可以），读取一直超时。修复：adb 是 root 时优先用 `su -c '…' 2000` 以 shell 用户启动服务端，不行再退回直接启动。
- 单测 5 个（消息编码对照 scrcpy 3.1、用本机 ServerSocket 扮演设备的完整往返、超时、哈希校验）；e2e 全过。
- 限制：只支持文本（不含图片/文件）；单次最多 256KB；设备的剪贴板会被覆盖（和 scrcpy 的行为一致）；没有在非 root 的普通手机上验证过（预期更简单，因为 adb 本来就是 shell 用户）；没有测浏览器里「读取本机剪贴板」的权限弹窗（Electron 里已放行 clipboard-read）。

### 实时投屏（H.264 视频流）——解决「卡顿」（2026-11-27）
- 原因：之前的投屏是 adb 截图轮询（约 2 帧/秒）+ 每次操作新起一个 `adb shell input` 进程（每次 100–300ms），所以又卡又慢。
- 现在：**实时流**——设备端 scrcpy 服务编码 H.264 → adb forward → 后端（`LiteStreamService`）经 WebSocket（`/lite-ws/device/{id}`，一次性票据鉴权、校验 Origin）转给前端 → WebCodecs 解码画到 canvas；触摸/按键/滚轮经同一条 WebSocket 反向发回，后端用 scrcpy 控制通道直接注入（没有额外进程）。放大后默认使用实时流（1280/30fps）；列表上的「实时投屏」开关打开时小窗也用实时流（480/15fps）；其余情况仍是截图（省设备和带宽）。窗口被遮住/页面隐藏时自动断流，实时流启动失败自动退回截图并提示原因。
- 设计要点：每台设备每个画质档位只开一路视频、多窗口共享；最后一个窗口关闭 5 秒后停止设备端服务；实时流总数上限 8（`callfans.lite.stream.max`）；慢的观看者丢帧到下一个关键帧，不拖累别人；前端只保留最新一帧再画，积压时丢旧帧，延迟不会越攒越大；设备旋转后从 SPS 解出新尺寸。协议格式对照 scrcpy 3.1 源码（Streamer.java、ControlMessageReader.java）核对；公共的启动/连接逻辑抽成 `ScrcpyLauncher`，剪贴板服务也改用它。
- 验证：31 个单测（新增 6 个：触摸/按键/滚动编码、非法输入、线路格式、参数吸附、6 组独立构造的 SPS 宽高解析含裁剪）；e2e 全过。**真机（172.25.58.3，已同意的那台）**：直连 WebSocket 收到 408×720 的 H.264，配置包 + 关键帧约 3.2 秒后到达（含设备端启动），静止桌面码率约 63kbit/s；真实 Chrome 页面里放大后 1.6 秒内出现实时画面，WebCodecs 解码正常，显示「实时 7.8 帧/秒」（画面静止时 scrcpy 只在有变化时才出帧，所以帧率取决于画面内容）。测试后设备上无残留进程和文件。
- **没有验证到的**：① 触摸/按键/滚轮经控制通道注入的**端到端效果和延迟**——测试时发现这台设备上有人在用（输入框里是你粘进去的 Mac 终端文字），我没有再向它发任何触摸，避免干扰；编码已单测，且控制通道已被剪贴板功能验证可用，但触摸消息本身未在真机上跑过；② 30 帧/秒在有动画画面时的实际帧率和码率；③ 同时开多路实时流的负载（上限 8 路）；④ 画面旋转后的尺寸切换。

### 大窗与矩阵页界面整理（2026-11-27）
- 用户反馈：大屏操作不正常、布局奇怪、界面差。复现并修复：
  1. **大窗**：之前「放大」只是把列表里的小卡片拉长，高度超出面板，底部按钮被截断。现在放大会弹出独立的大窗面板（右侧浮层，毛玻璃，不遮挡设备列表选择；Esc 或右上角关闭）：标题 + 状态（实时/截图 + 帧率，连接中会显示「正在建立实时画面…」，超过 4 秒还提示「首次使用需要下载并推送一个小组件，可能要等几十秒」）、按可用高度铺满的屏幕、侧边工具栏（导航/按键/剪贴板/输入文字，支持中文）；面板宽度按屏幕宽高比自适应，刚好包住内容。屏幕是「搬」进大窗的（Teleport，画布不重建），所以放大不会闪或重连；小卡片里留「已在大窗口中打开 / 收起」。
  2. **矩阵页工具栏文字竖排**：原因是应用图标那一排挤占宽度、标签被压成一个字一行。工具栏容器允许换行，标签 `nowrap`。
  3. **一排破图**：应用图标（`/social/oss/view/…png`）文件没有随导入数据带过来，接口返回 JSON 错误；现在图片类请求在文件缺失时返回灰色占位图（SVG），非图片返回 404。
- 验证：无头 Chrome 1440×900：破图 11→0；大窗里实时流出画面（canvas 423×752、「实时」标签），面板 598×816 刚好包住内容；工具栏单行显示。**触摸/按键/滚轮在大窗里的真机效果我仍没有验证**（该设备当时有人在操作，我没有发任何触摸）。

### 键盘输入 + 实时流帧率根因（2026-11-27）
- **键盘输入没反应的原因**：只实现了 Cmd/Ctrl+C、V 两个快捷键，普通按键根本没有转发到设备。现已补全（大窗里）：点击屏幕后键盘直接输入到设备——退格/回车/Tab/方向键/Home/End/PageUp/PageDown/Delete 作为键码直接注入；可打印字符和输入法选出来的文字（含 Mac 输入法里的中文，组词过程中不发、提交后一次性发）由隐藏输入口收集后经「写设备剪贴板 + 粘贴」送入（实时流下走 WebSocket 新增的 op 5，单次最多 4096 字节，不再每个字一个 HTTP 请求）。这样中英文都可靠，不受设备拼音输入法影响；Esc 关闭大窗；点大窗里的按钮/空白后焦点自动回到输入口。后端 REST 按键表同步补了 TAB/方向键/Home/End/PageUp/PageDown/ForwardDel。
- 页面级验证（拦截 WebSocket 发送、只记录不转发，没有向设备注入任何操作）：敲 `Hello 123` → 按顺序发出 `H`、`ello 123`；Backspace/Enter/←/Tab → 键码 67/66/21/61 的按下与抬起；输入法组词 `ni` 期间不发，提交 `你好，世界` 后发出一次；Esc 关闭。
- **顺带找到「卡顿」的真正根因（前一版的 bug）**：前端每收到一个配置包就重置解码器并请求关键帧，设备端收到「重置视频」又重发配置包+关键帧，形成自我循环：14 秒内解码器被重新配置 83 次、几乎每帧都是关键帧，帧率被压到约 8 帧/秒、画面还会闪。修复：配置字节没变就不动解码器，且配置时不再请求关键帧（后端在新观看者接入时请求一次即可）。修复后 14 秒：配置 1 次、1 个关键帧 + 131 个普通帧、0 次关键帧请求。
- 单测：后端新增 2 个（键盘文字→SET_CLIPBOARD 编码与序号递增、非法文字消息）；协议/屏幕服务共 13 个全过。仍未在真机上验证触摸与键盘注入的最终效果（只验证到发出的消息正确）。

### 底部导航条 + 模拟相机调研（2026-11-27）
- **导航条**：返回 / 主页 / 最近任务三个键从侧栏和卡片下方的文字按钮，改成和真实安卓手机一样的**屏幕正下方的三键导航条**（◁ ○ □，黑底，包在手机外框里），大窗和小卡片里都是；大窗侧栏只保留电源/音量/剪贴板/文字输入。验证：大窗里屏幕 399×708、导航条 399×44 紧贴其下；三个键在实时流下发出键码 4/3/187（按下+抬起）。
- **scrcpy 服务端下载改为多源并行**：之前先试 GitHub、超时 90 秒后才换代理，首次使用要等一分多钟；现在各来源并行、每个最多等 30 秒，谁先拿到哈希正确的文件就用谁（哈希已固定，代理源不会带来风险）。
- **测试事故（如实记录）**：这轮测试中，因为实时流首次启动较慢（临时实例没有缓存 scrcpy 文件、GitHub 下载超时），我的脚本在流未就绪时点了导航键，退回到了 REST 通道，**向 172.25.58.3 真实发送了返回、主页、最近任务三个按键**（只拦截了 WebSocket，没拦截 REST）；设备停在了「最近任务」界面，我随后又发了一次主页键让它回到桌面。之后的测试脚本改为在浏览器里拦截所有对设备的请求（REST 与 WebSocket 都只记录、不发送）。
- **模拟相机（还没做，需要你提供东西）**：
  - 原有实现只有前端的二维码部分（`SimulateCameraQrPopover` / `buildCameraQrPageUrl`，仅 `chipCode=AIBOX_L02`）：二维码编码的是 `<平台地址>/camera_web/index.html#p=VM<设备编号>*h=<平台主机>*r=<节点IP>,<ws端口>*t=<1 小时有效的令牌>`，手机扫码后打开 **camera_web 页面**，用手机摄像头推流，经平台的中继（说明文档里是 `remoteWsPort=5092/<connIp>/<wsPort>`）转到设备所在节点的 `ws_port`，设备端有对应的虚拟摄像头接收服务。
  - **camera_web 页面源码和设备端接收协议都不在这几个仓库里**；我想从你们测试平台（开发配置里的 test.callfansai.cn）只读地取该静态页面来看协议，被系统权限拦截了，没有绕过。
  - Lite 要做通需要：① camera_web 页面（静态文件）+ 它连接的 WebSocket/WebRTC 协议说明；② 手机和这台电脑要在同一局域网，Lite 需要**额外监听一个局域网端口**（现在只监听 127.0.0.1），只提供相机页面和带令牌的中继，不开放其他接口；③ 设备端的接收服务地址（`节点IP:ws_port`）从这台电脑要能连通（172.25.x.x 内网，已验证可达）。

### 手机扫码观看设备屏幕（2026-11-27）
- 方向（用户确认）：**设备画面 → 扫码的手机**（只看不控）。原来的「手机摄像头 → 设备」模拟相机仍未做（缺设备端虚拟摄像头接收协议；iOS 浏览器开摄像头还要求 HTTPS）。
- 入口：大窗侧栏「手机扫码观看」→ 弹出二维码（地址 `http://<本机局域网IP>:13201/lan/v/<令牌>`）。「完成」收起弹窗；「关闭共享」关闭局域网端口并吊销全部令牌。
- **安全边界**（用户同意仅限带令牌的投屏页）：局域网端口默认**关闭**，点开才用额外的 Tomcat 连接器监听 0.0.0.0:13201，应用退出/关闭共享时关闭；该端口上过滤器只放行 `/lan/**`、`/lan-ws/**`，其余一律 404；令牌 192 位随机、绑定单台设备、1 小时过期；观看者**只读**（后端丢弃除「请求关键帧」外的所有操作）；WebSocket 校验令牌和 Origin（无效令牌/跨源返回 403）；页面不带外部依赖、`no-referrer`、不缓存。**局限**：明文 HTTP，同一 Wi-Fi 里任何拿到链接的人都能在 1 小时内看到这台设备的屏幕——不要在不信任的网络上使用。
- **兼容性设计**：手机经局域网 http 打开属于非安全上下文，**所有手机浏览器都没有 WebCodecs**（我最初的版本因此全部退回截图）。现改为三级：WebCodecs（安全上下文时）→ **TinyH264 WASM 软解**（Apache-2.0，随页面 `/lan/h264.js` 提供，约 180KB，baseline 档；手机观看流让设备端强制 `profile=baseline`）→ JPEG 截图（约 2 帧/秒，任何浏览器都行）。解码器就绪后主动请求关键帧（否则要等约 10 秒）。
- 验证：LAN 地址上除 `/lan/**` 外全部 404；有效令牌页面 200、截图 200、无效令牌 410/403；用 iPhone UA 的手机尺寸 Chrome 经局域网 HTTP 打开，**WASM 软解出真实画面**（172.25.58.3 的桌面）；关掉 WebCodecs 的旧浏览器兜底也能出图；退出后 13201 已关闭，新启动时也是关闭的；设备上无残留。**没有用真实的 iPhone / 老 Android 测过**，iOS Safari 的 WASM 性能、旧机型帧率未知（软解 408×720@15fps 在近几年的手机上应当够用，但属于推断）；设备若输出非 baseline 编码（设备端忽略 profile 选项），页面会自动退回截图。
- **（追加）手机扫码后可操作设备**（用户要求，取代上面的「只读」）：手机页面支持触摸（点击/拖动/滑动，实时通道下是按下-移动-抬起事件，截图模式下是点击/长按/滑动经 `/lan/input/<令牌>` 的 REST，坐标用 0–1 比例由服务端换算）和底部返回/主页/最近任务三键。二维码弹窗里有「允许手机操作设备」开关，**默认开**；关掉则该令牌只读（后端丢弃所有操作，REST 返回 403）。无效令牌 410。**风险**：同一 Wi-Fi 里拿到链接的人 1 小时内可以操作这台设备（明文 HTTP），只给信任的人、不要在公共网络使用；用完点「关闭共享」。
- 验证：手机尺寸浏览器里拦截全部发往设备的消息核对——触摸坐标 (204,360) 正好是 408×720 画面中心，滑动、BACK/HOME/RECENTS 键码 4/3/187 都对；截图模式的 REST 同样；只读令牌不显示操作条。**真机（172.25.58.3）**：经手机令牌的实时 WebSocket 从屏幕顶部下滑，拉出了通知栏（截图为证），随后返回/主页键还原到桌面；REST 的主页键、点击也返回成功。过程中发现并修掉一个 bug：页面里 `var send=null` 写在 `live()` 之后，把刚设好的发送函数覆盖了，实时模式的操作全部误走 REST。**没有用真实 iPhone 触摸测过**（iOS Safari 的触摸事件行为未验证）。

### 操作流畅度测量与优化（2026-11-27）
- **先量再调**（172.25.58.3，拉通知栏再收起，可还原）：设备→后端段拉动时每秒约 29 个视频包、间隔中位 33ms、p90 约 40ms；触摸→首个画面变化 65–70ms（首次 222ms 含启动）。桌面大窗浏览器内：解码中位 2.1ms（最大 3.4ms）、绘制 28–29 帧/秒、主线程无长任务。结论：**设备/后端/桌面端浏览器都不是瓶颈**。headless 里的绘制间隔约 50ms 是无头浏览器 rAF 的限制，不能代表你的 Electron 窗口。
- **真正的问题在手机观看页**：固定 15 帧/秒，且 YUV→RGB 用 JS 逐像素转换。已改：① 手机流提到 **30 帧/秒**；② 颜色转换改用 **WebGL 着色器**（不支持 WebGL 时退回 JS）。实测每帧处理耗时 4.98ms → 1.93ms（Mac 上；其中约 1.5ms 是解码本身，转换部分从约 3.5ms 降到不足 0.5ms），手机上差距会更大。页面里留了耗时统计 `window.__cost`，`?js=1` 可强制旧路径做对比。
- 桌面大窗：去掉了面板的 `backdrop-filter` 毛玻璃（里面有 30 帧/秒的视频，每帧重新合成毛玻璃有额外开销），改为近乎不透明的底色。**这一项没有量化收益**（无头环境测不出 GPU 合成），属于预防性改动。
- **没验证到**：真实手机上的帧率与触摸跟手程度（我没有真实 iPhone/Android 测）；你电脑 Electron 窗口里的真实绘制帧率。若设备在 VPN 另一端，网络往返时延也会叠加在每次触摸上，这部分软件没法消除。

### 清晰度与流畅度（2026-11-27，用户反馈：投屏模糊、操作卡顿）
- 用户发来一段手机录屏（在「照片」临时目录里），**我的进程没有读取权限（Operation not permitted），没有绕过，所以没看到录屏**；以下基于已有数据和代码判断。
- **模糊的原因**：手机流只有 408×720，而手机屏幕物理宽度约 1170px，被放大近 3 倍；码率只有 2–3Mbps，baseline 档（手机软解只认它）没有 CABAC，压缩效率低，画面发糊有块。
- 已改：① 手机页面按解码能力**自动选清晰度**：流畅（720，设备端输出 408×720）/ 高清（1280，输出 720×1280，宽度 1.8 倍）。静止画面每秒只有约 1 帧，凑不够平均值，所以按「最大单帧耗时」估算（高清像素约 2.8 倍，估算 < 20ms 才升；高清档实测最大 > 28ms 退回并不再自动升）；右上角有「流畅/高清」按钮可手动切（手动后不再自动切）。② 码率表上调（720: 3M，1080: 5M，1280: 6.5M，1920: 9M）。③ 电脑大窗：高分屏（devicePixelRatio ≥ 1.5）用设备原生分辨率（最高 1920），否则 1280。
- 实测（Mac，手机尺寸浏览器）：流畅档每帧 1.7–1.9ms（最大 8.9ms）；高清档平均 3.5–3.8ms（最大 15.8ms），设备端输出 720×1280。自动档在这台 Mac 上升到了高清。**手机会慢几倍，高清档是否跟得上取决于机型，由自动逻辑兜底。**
- **没验证到**：真实手机上的清晰度观感、帧率和跟手程度；没有看到用户的录屏。若仍卡，最彻底的办法是启用 HTTPS 以获得硬件解码（WebCodecs，要求安全上下文，需要自签证书并在手机上点信任，iOS/Android 对自签证书下是否算安全上下文各不相同，需要实测），或改用 MSE 方案（iOS 17.1 之前的 iPhone 不支持）。这两项都还没做。

### 手机扫码页改 HTTPS + 硬件解码（2026-11-27）
- 局域网端口（13201，默认关闭，点「手机扫码观看」才开）现在是 **HTTPS（自签证书）**。证书用 JRE 自带 `keytool` 生成：RSA 2048、SHA256withRSA、有效 825 天，SAN = `localhost` + 本机当前局域网 IP；存 `~/.callfans/config/lan-tls.p12`（口令随机，存同目录 `lan-tls.pass`，均 0600）；本机 IP 变了（换 Wi-Fi）会重新生成。生成失败自动退回 HTTP（手机走软解）。`callfans.lite.lan.https=false` 可关闭。TLS 端口上同样只放行 `/lan/**`、`/lan-ws/**`（其余 404），HTTP 请求打到 TLS 端口返回 400。
- 页面是安全上下文后 WebCodecs 可用 → **硬件解码**：不再限 baseline，可以用 high 档；新增「超清」档（设备端输出 **1080×1920**，码率 9M），硬解默认进「超清」，按钮在 超清↔高清(720×1280) 之间切；不支持 WebCodecs 时仍是 软解流畅/高清（WASM，baseline）→ 截图 的原有降级链。服务端按 `hw=1` 参数决定是否 baseline 和是否允许 1920。
- 验证（Chrome，手机尺寸，`--ignore-certificate-errors` 模拟「点了继续访问」）：`isSecureContext=true`、WebCodecs 可用、实时（硬解）、设备端输出 1080×1920，文字边缘明显比 408×720 清晰；触摸 (540,960) 恰为 1080×1920 中心，导航键 4/3/187 正确；删掉 WebCodecs 后自动退回「实时（软解）」；只读令牌不显示操作条；TLS 证书内容（CN、SAN、有效期）核对过。同时修了状态栏里「仅观看」文案在可操作令牌下仍显示的错误。
- **最大的未验证点：真实手机的行为**。点击通过「证书不受信任」警告后，**iOS Safari / Android Chrome 是否仍把页面当作安全上下文（WebCodecs 是否出现）我没有在真机上确认**——桌面 Chrome 的 `--ignore-certificate-errors` 与手机上手动点继续访问不是同一回事。如果手机上没出现硬解（状态栏显示「实时（软解）」而不是「实时（硬解）」），说明这台手机在自签证书下不开放 WebCodecs，那就只能靠软解 720/1280，或者给手机安装并信任我们的证书（需要导出 CA 并在 iOS 的「证书信任设置」里手动启用，我还没做）。

### 借助官方 BgsSdk（camera_simulation 0.9.2）：手机扫码页改用官方通道（2026-11-27）
- 读了 `/Users/leo/socialWeb/camera_simulation` 的 `origin/0.9.2`（只读 git，没切分支、没改仓库）：它是原「模拟相机」camera_web 页面，用厂商 **BgsSdk.min.1.54.0.js**（全局 `redfinger`）连**设备所在节点的 WebSocket 网关**（`ws://<conn_ip>:<ws_port>`，仅 `AIBOX_L02` 型号；导入的设备里有 352 台），SDK 自己解码（WebCodecs / WASM）、渲染、收发触摸，并可设置 `setStreamConfig(宽,高,码率,fps≤120)`。官方 PDF（coreSdk文档-盒子）里有接口说明。
- **实测（172.25.58.3，直连与经电脑中转两种）**：连接 54ms 建立、首帧 178ms（scrcpy 路径冷启动 1.4–4s）；SDK 上报网络延迟 2–3ms；可到 1080×1920 @ 30/60 fps（scrcpy 路径是只在画面变化时才出帧）；触摸（SDK 的 sendTouchMulti）到画面首次变化 46/124/206ms——**触摸延迟本身和 scrcpy 同量级，没有量级上的下降**；真正的收益是：免冷启动、恒定帧率的 1080p、手机浏览器里更稳的硬解/兜底（SDK 自带 iOS 兼容处理）。
- **落地**：手机扫码页对「AIBOX_L02 + 允许操作」的二维码改用官方 SDK；其余（只读二维码、ARM_3588/云机等设备、SDK 失败时）仍走原来的 scrcpy 通道。手机够不到设备所在内网，所以电脑上新增 WebSocket **中转** `/lan-bgs/<令牌>`：把消息原样（文本/二进制、保序、不解析不记录）转到该设备自己的节点网关，上游地址由数据库的 `conn_ip`/`ws_port` 决定（IPv4 与端口校验），客户端不能指定；只接受「允许操作」的令牌（官方协议里触摸与握手混在一起，中转处无法只读化，所以只读令牌继续用 scrcpy 的只读通道）；WebSocket 单条消息上限放宽到 256KB。页面里有返回/主页/菜单键和「流畅/高清/超清」切换（540×960、720×1280、1080×1920；开头申请画质会被 SDK 忽略，所以检测到分辨率和目标不符就重试，最多 3 次）。
- **踩到的坑（都已修）**：① 端口过滤器只放行 `/lan/`、`/lan-ws/`，新加的 `/lan-bgs/` 被 404，SDK 报 2004；② 页面全局样式 `canvas{display:none}` 把 SDK 的 canvas 也隐藏了（iPhone UA 下 SDK 用 canvas 渲染），且强制 100% 宽高会拉变形；③ SDK 解码画布 1088 宽，右侧 8 像素是绿的，用 CSS 裁掉；④ 官方 SDK 默认会向厂商 `gathers.gc.com.cn` 上报错误和埋点（`isReport`/`isReportET`），已显式关闭。
- **第三方脚本**：官方 SDK 运行时会从厂商 CDN（`yunapp-static.cdn.bcebos.com`）下载 `ffmpeg.v2.min.js`、`vcodec-wasm-v1.wasm`、`DecoderH264v3.min.js`（拦掉就停在 720p/15fps，放行才有 1080p/30fps）。**这些脚本能控制设备，不应在运行时从外网拉**——现已把三个文件固定随应用提供（`/lan/dec/`，白名单文件名），SDK 的 decoder 地址指向本机；页面另加了 CSP（只允许本机的脚本和资源，`callfans.lite.lan.csp=false` 可关）。已验证页面运行期只访问本机，仍是 1080×1920 @ 30fps、延迟 2ms。固定文件的 sha256：`DecoderH264v3.min.js` 1c61dede…baac6、`ffmpeg.v2.min.js` cd6e6a03…dd65、`vcodec-wasm-v1.wasm` 69e01c53…03e0。
- **需要你确认**：BgsSdk 及这三个解码器是厂商的商业组件，现在随 Lite 安装包一起分发（原样未改动）——请确认你们与厂商的授权允许这样分发。
- **仍未做/未验证**：电脑端大窗还是 scrcpy（没接官方 SDK；桌面端已经够流畅，且 SDK 是全局单例，多窗口不适合）；没有用真实 iPhone/Android 手机测过（在手机尺寸 Chrome + iPhone UA 里验证）；iOS Safari 在自签证书下是否开放 WebCodecs 仍未确认；摄像头推给设备的「模拟相机」本身仍没做（SDK 有 `isCameraLive`/`startCameraStream`，现在有了通道，可以接着做）。

## 手机摄像头 / 麦克风 → 设备（官方 BgsSdk 通道）
- 做法：手机页面 `startBgs` 里开启 `config.isCameraLive / isMicrophoneLive`，并在 `setupMedia()` 里接 `onSensorInput`（199 前置相机、212 后置相机、211 麦克风）和 `onOpenCameraFail`。**设备里的应用真正请求相机/麦克风时**，SDK 才向手机浏览器申请权限并把流经已有的 `/lan-bgs/<令牌>` 中转推给设备；中转不需要改（原样转发）。
- 页面：顶部出现状态条「设备正在使用手机相机、麦克风 · 点此切换镜头」（多个镜头时循环切换；只有一个镜头或没在用相机时，点击＝关闭相机和麦克风，再点恢复）。无 HTTPS 时显示「需要 HTTPS 访问」；权限被拒显示提示。CSP 已含 `media-src mediastream:`，无需放宽。
- 限制：浏览器只在安全上下文开放摄像头/麦克风，所以必须走 `https://`（二维码默认就是）；只在允许操作的二维码 + AIBOX_L02 设备（官方通道）下可用，其他情况（scrcpy 通道）没有这个功能。
- 验证：用桩服务 + 假摄像头/麦克风的 Chrome 验证了页面逻辑（配置开启、状态条随 199/212/211 变化、getUserMedia 取到音视频轨）。**没有验证**：真机上由设备应用触发相机请求后画面/声音是否真的出现在设备里（需要在设备上打开一个会用相机的应用，我没有对设备做此类操作）；iOS Safari 自签证书下的权限弹窗行为。

## 设备声音外放到手机（官方通道）
- `config.isAudioPlay=true` + `setupSound()`：手机页面左上角喇叭按钮（🔊/🔇）。浏览器要求先有一次点击/触摸才允许出声，所以首次触摸时调用 `audioPauseOrResume(true)`；之后喇叭可开关。声音随官方通道经中转到手机，中转不用改。
- SDK 的 AAC 解码有三条路（MSE/Faad2/aurora）；iPhone 没有 MSE，要用 Faad2，它运行时会从厂商 CDN 下载 `faad2.min.js`(22,132 B, sha256 bc107a82…) 和 `vcodec-faad-v1.wasm`(306,231 B, 19f102f3…)。已和其他解码器一样固定随应用提供在 `/lan/dec/`（白名单扩到五个文件），CSP 下不访问外网。授权问题同前。
- 验证：桩页面里喇叭开关、首次触摸启动、`getAudioState` 变化正常。**没验证**：设备真的在播放/录制声音时手机能否出声（设备端要先有音频输出，且 AIBOX 固件需开启音频压码）、iPhone 实机。静音开关/系统音量开到最低时手机仍无声属浏览器行为。

## 修复：点击「任务」等顶层菜单后侧栏/顶栏消失（2026-11-27）
- 根因：种子菜单里「社媒账号 / 任务 / 计划 / 工作台 / 活动」是顶层叶子菜单（component 非 `/layout`），前端 `router/guard.ts` 把它们直接作为顶层路由注入，渲染在 BasicLayout 之外。
- 修复：`mapMenuToRouteWithParent` 对顶层叶子菜单自动套一层 BasicLayout（父路由名 `menu-<id>-shell`，子路由保持原名）。无需改库，已安装的库也生效。
- 验证：临时实例登录后，/task、/account、/planned、/device/mobilemanage 都带侧栏，截图确认。
- 设备执行任务：**本地执行器（阶段 3）尚未实现**，Java 仍指向已废弃的 RPA 服务，「立即执行」目前无法在设备上跑通；缺 sma-autoui 版本号、rpa_process 流程数据等输入（见 §4.2.16）。没有在真机上试跑任何任务。

## 本地脚本执行器 · 第一刀（2026-11-27）
- **做法（比 §4.2.12「剔除 RpaClient」小得多）**：不改 Java 里 51 处 `RpaClient` 调用，而是在 Lite 里实现一组**与旧 RPA 同形的本机接口** `/rpa-local/**`（`LiteScriptController`），`callfans.rpa.baseUrl` 指向它；排队/准入/超时/终态联动原样复用，执行换成 `LiteScriptRunner`（起 Python 子进程）。已确认运行时 `baseUrl` 生效为 `http://127.0.0.1:<port>/rpa-local`。
- 接口：`POST /jobs/run`、`POST /jobs/stop`、`GET /jobs/tasks/?job=`、`GET /jobs/?name=`、`POST /socials/execute/state`、`GET /socials/publish/link/?job_id=`（读日志 `TEXT_LINK>…<TEXT_LINK`）、`GET /processes/`。**只接受回环地址且无 Origin 头**；`/rpa-local/**` 在 Security 里 permitAll（控制器自己校验）。
- 执行器：`process_id`（UUID）→ `social_rpa_process.rpa_id → name` → 在 `callfans.lite.script.home`（环境变量 `CALLFANS_SCRIPT_HOME`，指向 sma_autoui 检出目录）的 `script/**/<name>.py`；命令 `python -u <脚本> -j <job> -d <设备> -p Android -u <appium> -a 5037 -<变量> <值>…`；同设备互斥、全局并发 8、24 小时硬超时、取消杀整棵进程树（5 秒后强杀）；日志 `~/.callfans/task-logs/<job>-<n>.log`；变量名含 password/token/secret/key 等的值在**启动命令行日志**里写 `***`。
- 验证（临时实例 + 假脚本，**没碰任何设备**）：成功/失败(退出码3)/取消/同设备占用/未知脚本/Origin 被拒/链接提取/状态聚合 全部符合预期；取消后无残留 python 进程。
- **还没做（因此「立即执行」在真机上仍跑不通）**：① `social_rpa_process` 是空的——需要你导出现网 `rpa_process`（`id`=UUID 与 `name`）才能把任务里的 scriptId 映射到脚本；② Python 3.12 + `sma-autoui` 依赖（本机只有 3.9）、Appium 3.8 + uiautomator2 的安装与启动（实例池、就绪探测、会话清理）；③ 脚本直连 MySQL/Redis/Java HTTP 的库改造（§4.2.10）；④ 脚本**自己输出**的日志不脱敏（密钥可能被脚本打印）、命令行里变量值对同机进程可见；⑤ 重启恢复、日志 SSE、过程时间线；⑥ 云机隧道 adb 连接。

## 设备扫码投屏：整体做法总结（2026-11-27，汇总前面各节）
> 目标：在电脑上点「手机扫码观看」，手机扫码后在浏览器里看到设备画面，并可（按需）操作设备、把手机摄像头/麦克风给设备用、听到设备声音。零安装（手机端只用浏览器）。

### 1. 总体结构
```
手机浏览器 ──https://电脑局域网IP:13201/lan/v/<令牌>──▶ 电脑上的 Lite 后端（额外 Tomcat 连接器 13201，默认关闭）
                                                          │  ① scrcpy 通道：/lan-ws/<令牌>  → 设备上的 scrcpy server（adb）
                                                          │  ② 官方通道：  /lan-bgs/<令牌> → 中转 → 设备所在节点 ws://ip:port（BgsSdk）
                                                          └  ③ 兜底：      /lan/snap/<令牌> JPEG 截图轮询 + /lan/input 输入
```
- 手机访问不到设备所在内网，所以**一切经电脑中转**；电脑是唯一能到设备的一方。
- 电脑大窗投屏走另一条（`/lite-ws/device/{id}`，ticket 鉴权，scrcpy 3.1 H.264），不受此节影响。

### 2. 分享与访问控制（LiteLanShareService / LiteLanController）
- 点「手机扫码观看」才打开 13201（HTTPS，自签证书，`~/.callfans/config/lan-tls.p12` 由 JRE keytool 生成，局域网 IP 变化时重新生成，文件 0600）；关闭分享即关端口。
- **令牌**：192 位随机，1 小时有效，绑定一台设备，带「允许操作」标志；二维码里只有令牌。
- **LanPortFilter**：13201 上只放行 `/lan/**`、`/lan-ws/**`、`/lan-bgs/**`，其他一律 404（管理后台、`/rpa-local` 等都不暴露给局域网）。
- 页面带 CSP（只加载本机脚本/资源，`media-src` 含 `mediastream:`）；WebSocket 握手校验 Origin==Host；只读令牌不能发送任何输入（后端强制，不是前端隐藏）。

### 3. 三条通道与选择顺序（页面 `fetch('/lan/info/<令牌>')` 决定）
1. **官方通道（BgsSdk）**：设备型号 AIBOX_L02 **且**令牌允许操作 → 用厂商 SDK（`/lan/bgs.js`，原样未改）。手机 SDK 连电脑 `/lan-bgs/<令牌>`，`LiteBgsRelay` 把消息**原样**转给该设备自己的节点（地址只取自数据库 conn_ip/ws_port，手机不能指定；不解析、不记录）。画质可切 540×960 / 720×1280 / 1080×1920，30 帧；SDK 的画质申请要等第一次 `onRunInformation` 后发，不符则重试（最多 3 次）。
2. **scrcpy 通道**：其他设备或官方通道不可用 → 手机连 `/lan-ws/<令牌>`，后端把 scrcpy server 推到设备（`/data/local/tmp`）取 H.264 + 控制 + 剪贴板。`hw=1`（HTTPS 下有 WebCodecs）→ 硬件解码、High profile、最高 1920；否则 baseline + TinyH264(WASM) 软解 + WebGL YUV→RGB，≤1280，30 帧。
3. **截图兜底**：以上都不可用 → JPEG 快照轮询；输入走 `/lan/input/<令牌>`（0–1 比例坐标，只读令牌返回 403）。

### 4. 为什么是 HTTPS
- WebCodecs 硬解、`getUserMedia`（摄像头/麦克风）都**只在安全上下文**（HTTPS/localhost）可用；手机访问 `http://局域网IP` 没有这些能力。所以二维码默认 https，手机上要点一次「接受证书警告」。

### 5. 厂商 SDK 的外部依赖处理
- SDK 运行时默认从厂商 CDN 下载解码器，不下载则画质卡在 720p/15fps；且默认向厂商上报错误和埋点。Lite 的处理：把解码文件**固定随应用提供**在 `/lan/dec/`（白名单 5 个：`ffmpeg.v2.min.js`、`DecoderH264v3.min.js`、`vcodec-wasm-v1.wasm`、`faad2.min.js`、`vcodec-faad-v1.wasm`），`redfinger.decoder.url/httpsURL` 指回本机；`isReport/isReportET=false`；CSP 保证页面不访问外网。**已验证只访问局域网这台电脑。**
- 授权风险：BgsSdk 与这 5 个文件是厂商商业组件，原样随包分发，**授权是否允许仍待你向厂商确认**。

### 6. 手机摄像头/麦克风 → 设备
- SDK `config.isCameraLive / isMicrophoneLive = true`；设备里的应用请求相机（199 前置、212 后置）或麦克风（211）时，SDK 才向浏览器申请权限并把流经同一条中转推给设备；页面顶部状态条显示使用中，点击切换镜头 / 关闭 / 恢复。必须 HTTPS；只在官方通道可用。

### 7. 设备声音 → 手机外放
- `config.isAudioPlay=true` + 左上角喇叭按钮；浏览器要求先有一次触摸才能出声，首次触摸时 `audioPauseOrResume(true)`。AAC 解码依次尝试 MSE / Faad2 / aurora；iPhone 无 MSE，靠自带的 `faad2.min.js`+wasm。

### 8. 性能与实测
- 官方通道（172.25.58.3）：连接 54 ms、首帧 178 ms（scrcpy 冷启动 1.4–4 s）；SDK 上报网络延迟 2–3 ms；1080×1920@30。**触摸到画面首次变化 46/124/206 ms，与 scrcpy 同量级——延迟本身没有数量级的下降**，收益在无冷启动、恒定帧率、手机浏览器更稳。
- scrcpy 通道的优化：30fps、WebGL 渲染、硬解（HTTPS）、按分辨率给码率、画质自适应、去掉毛玻璃 backdrop-filter。

### 9. 已验证 / 未验证
- 已验证（无头 Chrome 模拟 iPhone UA，经局域网 HTTPS）：官方通道出画面与触控（下拉通知栏+返回键）、只读令牌被中转 403、CSP 下只访问本机、画质切换、摄像头/麦克风状态条与 `getUserMedia`（假设备）、喇叭开关。
- **未验证**：真实 iPhone/Android 手机（iOS Safari 自签证书下是否开放 WebCodecs / 权限弹窗）；设备应用真正请求相机后画面/声音是否进入设备；设备真的在放声音时手机是否出声（取决于固件是否压码音频）。
- 桌面大窗仍是 scrcpy（SDK 是全局单例，不适合多窗口）。

### 10. 主要文件
`LiteLanShareService`（令牌/端口/证书/过滤器）· `LiteLanController`（页面、`/lan/*`、SDK 与解码器分发、整页 JS：`startBgs/startNormal/setupMedia/setupSound`）· `LiteStreamWebSocketConfig`（`/lan-ws`、`/lan-bgs` 与鉴权）· `LiteBgsRelay`（节点中转）· `LiteStreamService/Protocol`（scrcpy 流与控制）· `backend/admin/src/main/resources/lan/`（bgs.js、h264.js、dec/*）· `SecurityConfig`（permitAll 路径）。

## 本地脚本执行器 · 第二步：真机跑通（2026-11-30）
- **去掉「磁盘挂载检查」**：`SystemTaskServiceImpl.createRunJobBody` 里 FT 类任务的「检查 /sdcard/Movies 挂载、失效就重启设备并等 2 分钟」整段删除，FT 任务和其他任务一样走普通的 adb 连接。`checkDiskExists/rebootDevice` 方法留着没人调用（可清理）。
- **脚本来源改为数据库里的 code**：现网脚本代码就存在 `rpa_process.code`。已用 `scripts/import_csv.py --tables social_rpa_process` 导入 216 行（190 行有代码；自动备份了库）；任务里的 `scriptId`（带连字符 UUID）与 CSV 的 `rpa_id`（32 位无连字符）去掉连字符后匹配——**当前 93 条应用功能里 75 个不同的 scriptId，72 个能匹配上，3 个没有对应脚本**。执行时把 `code` 写成 `~/.callfans/scripts/<id>.py` 再运行。
- **运行环境（不动系统 Python）**：`~/.callfans/runtime/py`（uv 装的 CPython 3.12 + `requirements.txt` 依赖 + 以非可编辑方式安装 `sma-autoui` 1.3.2 源码）；`~/.callfans/runtime/appium`（Appium 3.8.0 + uiautomator2 8.7.0，npm 缓存也放在 runtime 下，避开 `~/.npm` 权限问题）。国内镜像：PyPI 清华、Python 构建 npmmirror、npm npmmirror。
- **启动器 `lite_run.py`**（随 jar）：库不读环境变量，所以用它在运行脚本前覆盖 `Config.SERVER_URL / REDIS_* / DB_HOST …`，不改库源码。注入内置 Redis 的端口与口令（环境变量，不进命令行）、`DB_HOST/TDENGINE_HOST=127.0.0.1`（Lite 没有 MySQL/TDengine，快速失败）。
- **adb/Appium**：`LiteScriptRunner` 自己确保 Appium 在 `127.0.0.1:4723/wd/hub` 运行（没有就用 runtime 里的启动，日志 `~/.callfans/logs/appium.log`；ANDROID_HOME 指向 `runtime/sdk` 里指向 adb 的软链），任务前在 **Lite 专用 adb server（15037）** 上 `adb connect`，传 `-a 15037 -s <8200+序号> -v {}`；应用退出时一并结束 Appium。
- **与旧 RPA 的兼容修正**：`start_time/finish_time/create_time` 用**秒**（`TaskServiceJob` 用 `Instant.ofEpochSecond` 解析）；`Timeout` 对外按 `Failed`（旧扫描任务不认 Timeout）；发帖链接放 `data`（旧代码读 `getData()`）；`taskScanServiceJob` 在 Lite 里的频率由每分钟改为每 5 秒（现网是 3 秒）。
- **真机验证（经用户同意，172.25.58.3，只跑「close_app」：回桌面、清最近任务）**：两次都 `Successful`——Appium 会话建立、发 HOME/APP_SWITCH/上滑、断开均在日志里；`/jobs/tasks` 的状态与时间正确。脚本末尾的产物上传报「未找到对应的任务日志」，因为是绕过任务直接调用、没有 `SystemTaskLog.rpaJobId`，走正式任务入口时会有。
- **没验证**：① 从界面点「立即执行」走完整 Java 链路（派发→排队准入→`runProcess`→扫描回填终态→产物上传）——我没有本机管理员口令、也没有为此造任务；② 172.25.13.2 等另外 4 台 adb 连不上（TCP 5555 开着但 adb 一直 offline，原因未查：像是 ARM 盒子侧要求特定的 adb 入口），目前验证过能连的只有 172.25.58.3；③ 其他脚本（发帖/养号/采集）依赖 MySQL（登录态 `LoginChecker`、技能库等）、LLM 密钥、素材文件，**会因没有 MySQL 而失败或降级**，需要按 §4.2.10 把库的 DB 访问改成走 Java HTTP；④ 云机（CLOUD_PHONE）走隧道的 adb 连接未接；⑤ 脚本自己打印的日志不脱敏。

## 矩阵页：设备勾选 + 大窗可拖动（2026-11-30）
- 问题：非云机设备的卡片是 `LiteScreen`，没有勾选框；「执行任务」等批量操作读取的是 `device.check`（`BtnOptions.checkedIds`），没有勾选就得到「请选择设备」。
- 修复：`LiteScreen` 卡片标题栏左侧加 `el-checkbox`，直接读写 `device.check`（与云机卡片一致，Sortable 已把 `.el-checkbox` 排除在拖拽之外）；「全选/反选/本次操作 N 台」随之生效。
- 大窗口可拖动：按住大窗标题栏拖动（transform 平移，标题栏至少留 80px 在窗口内），松手保留位置，关闭大窗复位；标题栏上的按钮不触发拖动。
- 验证（临时实例 + 阻断设备接口，没碰设备）：加入 2 台后出现 2 个勾选框，点击后「本次操作 2 台/共 2 台」；大窗向左拖 300、向下拖 80 像素，位置恰好变化 (919,64)→(619,144)，关闭按钮仍可用。**没验证**：勾选后真正点「执行任务」走完提交（需要真实登录与任务表单）。

## 任务失败 / 日志「系统异常」/ 没有实时日志（2026-11-30，用户反馈）
- **现象与根因**（读 `~/.callfans/logs/backend-console.log` 与 `~/.callfans/task-logs/*.log`）：
  1. 任务「采集意向评论」在 172.25.58.3 上派发成功、`/rpa-local/jobs/run` 也收到，但脚本一启动就 `ImportError: cannot import name 'upload_image' from 'sma_autoui.common'`——**数据库里的旧脚本按旧版库写**，新版库（master，2026-11-16 起）把 `upload_image / upload_document / FileSync / RedisReporter / short_url_to_long` 从 `common` 门面移除，`sma_autoui.flows` 已于 2026-10-05 并入 `ai` 包。
  2. 点「查看日志」请求 `/cloud/rpa/v1/jobs/tasklog/?task_id=…`（旧 RPA 的日志接口），Lite 没实现 → `No static resource` → 前端「系统异常」。
  3. 派发时还请求 `/rpa-local/robots/board/`（板卡注册），同样没有 → 日志里一条 ERROR（不影响执行）。
- **修复**：
  - 新增 `LiteTaskLogController`：`GET /cloud/rpa/v1/jobs/tasklog/?task_id=<作业号-序号>&offset=<字节偏移>`，走登录鉴权，返回 `{log, offset, finished}`（`code:200` 与 `data` 兼容前端）；`task_id` 严格校验 `^[0-9a-f-]{36}-\d{1,4}$`，防路径穿越；单次最多 256KB、不在多字节字符中间截断；**日志展示前脱敏**（名称含 password/passwd/pwd/token/secret/api_key/authorization 的值替换为 `***`）。
  - 前端「任务运行日志」页：每 2 秒按偏移增量拉取并追加、近底部时自动滚到底，标题旁显示「实时更新中」，任务结束后停止。
  - `/rpa-local/robots/board/` 加空实现（接受并忽略）。
  - 失败原因：任务 `remark` 现在带脚本最后一行报错，例如「脚本退出码 1：ImportError: …」。
  - **旧脚本兼容层**（`lite_run.py` 的 `_compat()`）：补回 `common.upload_image / upload_document / short_url_to_long / RedisReporter`（实现取自旧版库，上传仍走 Java 的 `/social/device/task/upload|doc/upload`）和一个 `FileSync` 占位（Lite 没有 SFTP 数据处理服务，调用时打印「不可用」并返回 None，不假装成功）。
- **效果（静态检查，用 DB 里的脚本代码对 master 库做 import 检查，未真机运行）**：应用功能引用的 80 个脚本里，能导入的由 **49 个升到 69 个**；仍失败 6 个：`tiktok_nurturing / xhs_nurturing / x_nurturing / threads_nurturing / tiktok_intent_comment_scraper`（用旧 `sma_autoui.flows`，要换成 `ai` 包的新写法）和 `xhs_note_publisher`（用旧 `common.notifier`）；另有 5 个应用功能引用的脚本 ID 在导出的 `rpa_process` 里没有。**用户这次点的「采集意向评论」就是被 `flows.EvaluateCommentFlow` 挡住的**，只能换脚本（仓库里有较新的 `script/tiktok/base/tiktok_intent_comment_leads.py`，但库里没有它的记录）或还原到旧版库——**现网 `sma-autoui` 版本号仍需你提供**。
- 验证（临时实例，复制库、假脚本、**没碰设备**）：日志页拉到的行数随脚本输出 1→8→12→16→18 增长，运行中显示「实时更新中」、结束后消失；`password=Hunter2secret token: abc123xyz` 显示为 `password=*** token: ***`；任务不存在返回空。**没验证**：在真实任务里点「查看日志」（需要登录）。
- 未处理：`mobile_system_notify.message_content NOT NULL` 导致「任务开始」站内通知写库失败（被捕获，不影响执行）；定时任务线程里 `MyMetaObjectHandler` 因无登录用户打印 `loginUser is null` 的错误日志（噪音）。

## 脚本来源：同名以仓库 master 为准（2026-11-30，用户确认「sma-autoui 最新代码在 master」）
- 结论：库（`sma-autoui` 1.3.2，master `d21a81a`，已装进 `~/.callfans/runtime/py`）就是最新的；问题在**脚本**：`rpa_process.code` 里有一批旧代码，和仓库 master 的同名文件内容都不一致（35 个同名里 0 个相同）。
- 做法：`LiteScriptRunner.resolveScript` 先按名字找 `~/.callfans/runtime/scripts/script/**/<名>.py`（master 的 `script/`，已用 rsync 放入，排除 test/old；文件带 UTF-8 BOM，Python 运行没问题），找不到才用库里的 `code`（只在平台库里维护的脚本）。显式配置 `CALLFANS_SCRIPT_HOME` 时改用 `<该目录>/script`。
- 复检（静态 import 检查，应用功能引用的 75 个有记录的脚本）：仓库文件 28 个全部可导入、库里 code 42 个可导入，**仍失败 3 个**：`tiktok_nurturing`、`xhs_nurturing`、`tiktok_intent_comment_scraper`——它们只存在于平台库、仍用已删除的 `sma_autoui.flows`；另有 2 个无代码、3 个在导出里没有记录。
- 这 3 个在仓库里可能对应改名后的 `tiktok_ces_nurturing / xhs_ces_nurturing / tiktok_intent_comment_leads`（`tiktok_intent_comment_leads` 与旧脚本同一份说明、同样要求 `-target_url_list`），但**变量不一致**（旧脚本的 `key_word/is_commit_filter`、养号的 `like_prob/search_word/…` 在新脚本的命令行参数里找不到），所以**没有做自动别名**，需要在「应用管理」里把这些应用功能改指向新脚本并按新参数配置变量。
- 未自动化：`~/.callfans/runtime/scripts` 目前是手工 rsync 的（安装包不带脚本、也还没有「从仓库同步脚本」的按钮）；换一台机器要重复这一步（以及 `runtime/py`、`runtime/appium`——首次启动的运行时下载器仍未做，§4.2.8）。

## 任务列表：点「状态」直接看日志（含执行中，实时）（2026-11-30，用户反馈）
- 需求：任务行展开后，点「状态」直接看日志，执行中的任务也能看，并实时刷新。
- 做法：把日志查看抽成组件 `views/Task/component/TaskLogViewer`（CodeMirror 只读 + 每 2 秒按字节偏移增量拉取 + 近底部自动滚动 + 「实时更新中」标记）；`/tasklog` 页面和任务列表共用它。任务列表点状态改为在**当前页右侧抽屉**里打开（不再新开浏览器标签），抽屉头有「新窗口打开」。
- 任务号解析：`getTaskLogPageTaskId` 在没有 `rpaTaskId` 时用 `rpaJobId-1`；后端 `readLog` 也接受只给作业号（36 位）的情况。
- 验证（临时实例：复制库、假脚本、阻断设备接口，没碰设备）：把一条任务记录改成「执行中」并指向一个 15 秒的假任务，展开该行、点状态 → 抽屉打开，日志行数 21→25→29 随输出增长，「实时更新中」在任务结束后消失；`password=*** token: ***` 脱敏正常。另确认 `lite_run.py` 的环境变量覆盖对 `Config.SERVER_URL / REDIS_* / DB_HOST` 生效。
- 没验证：真实任务（需要登录）；排队中（还没起脚本）的任务点状态会看到「暂无日志数据」，不会有日志。

## 脚本表整体替换为最新 rpa_process 导出（2026-11-30，用户提供 `~/Downloads/rpa_process.csv`）
- 新文件是 **RPA 服务自己的 `rpa_process` 表**（列：`id`=32 位 UUID、`version`=latest、`create_time/update_time` 为秒级时间戳、无 `rpa_id/process_version/creator_id`），共 84 行、全部有代码；与旧导出只有 63 个 ID 重叠（旧 216 行里 153 个不在新表）。
- 新增 `scripts/import_rpa_process.py`（列映射 + **清空后整体替换**，单事务、自动备份、应用运行时拒绝、先报告覆盖情况，支持 `--dry-run`）。已执行：`social_rpa_process` 216 → **84** 行；备份 `~/.callfans/db/app.sqlite.before-rpa-process-20261130-110440`（要回滚就退出应用后用它覆盖 `app.sqlite`）。
- **发现本机检出的 sma_autoui 落后**：`/Users/leo/rpaProjects/sma_autoui` 本地 master 停在 11-25，`origin/master` 已到 11-27（多 12 个提交，含 `Driver.start_deadline/expired` 等新 API，新 CSV 里的脚本已依赖它们）。处理：只 `git fetch`，**不动你的工作区**；用 `git archive origin/master` 导出到临时目录，重装进 `~/.callfans/runtime/py`（sma-autoui 1.3.2 @ origin/master 76880aa），并重新同步 `~/.callfans/runtime/scripts/script/`。
- 复检：新表里与仓库同名的 74 个脚本，代码与 origin/master **逐个一致（规范化换行/BOM 后 74/74）**；应用功能引用的 78 个脚本 ID：**54 个能找到且可导入**（46 个用仓库文件、8 个只在库里）、0 个导入失败；**24 个在新表里找不到**（旧的 `tiktok_nurturing / xhs_nurturing / tiktok_intent_comment_scraper` 等旧脚本随新导出被淘汰，所以现在表现为「找不到」而不是「导入失败」）。这 24 个应用功能需要在「应用管理」里改指向新表里的脚本。
- 未验证：没有在真机上跑任何新脚本。

## 应用功能 ↔ 新脚本匹配（2026-11-30，用户要求「帮我匹配」）
- 背景：新 `rpa_process` 导出里找不到 24 个应用功能引用的旧脚本 ID。**新脚本的参数名也变了**（`add_dataclass_arguments` 严格 `parse_args()`，传入不认识的 `-xxx` 会直接报错退出）：例如旧表单的 `seconds` → 新 `coolapk_nurturing` 的 `run_seconds`；旧 `targetUrl/text/keyWord…` → 新 `target_url_list/comment_list/comment_match_keywords…`。所以「只改脚本 ID」不够，表单字段（`form` 里的 `prop`）也得对得上。
- 已匹配（3 个，改了 `social_app_form.script_id`；备份 `~/.callfans/db/app.sqlite.before-match-20261130-110824`）：
  1. YouTube / 信息同步 → `youtube_信息同步`（表单无字段，无需改）
  2. 小红书 / 信息修改 → `xhs_profile_editor`（表单复制自同应用已可用的「账号装修」）
  3. 新浪微博 / 图文_楼中楼评论 → `weibo_nested_comment`（表单复制自已可用的「视频_楼中楼评论」）
- 另有 10 条是「所属应用已不存在」的孤儿行（功能名 123/23/555/养号/发帖/短链评论 等，大多是测试数据，界面上看不到），没有处理；其中酷安养号、TikTok 发帖、小红书楼中楼、微博楼中楼在同类应用下**本来就有指向新脚本的可用功能**。
- **没有新脚本可对应、未处理（13 条）**：Facebook/发布Story帖、TikTok/多平台发帖、TikTok/屏幕滚动、YouTube/养号、YouTube/发short帖、小红书/信息同步、小红书/发布文字-指定模板、小红书/发布文字-随机模板（新 `xhs_note_publisher` 没有 `template/idea` 参数）、小红书/数据采集（旧是抓取，新 `xhs_metrics_tsdb_scraper` 是时序指标，参数 `n_posts`≠`analyze_n_posts`）、微博/233、快手/发帖（可能是 `ks_video_publisher` 或 `ks_image_publisher`，旧表单有新脚本不认的 `ai_generated_content`，需你定）、新浪微博/信息同步（旧脚本其实是「基础互动评论」，配置本身就错位）、新浪微博/修改App应用权限（新 `xhs_permission_setter` 是小红书专用，参数不同）。
- 未验证：匹配后的功能没有在真机上跑过。

## 快手「发帖」拆成两个功能（2026-11-30，用户：「这俩都是发帖的」）
- 快手只有一个「发帖」功能，而新脚本分成 `ks_video_publisher`（视频）和 `ks_image_publisher`（图片）。一个功能只能指一个脚本，所以拆成两个：原功能改名 **「发布视频」→ `ks_video_publisher`**，新增 **「发布图片」→ `ks_image_publisher`**（id 2046163083067400312，其余列复制自原功能）。
- 两个表单都去掉了新脚本不认的 `ai_generated_content`（AI声明），保留 `file / images_nums / text`。`ks_image_publisher` 另有可选参数 `content`（正文），表单里没加，需要的话在「应用管理」里加。
- 备份：`~/.callfans/db/app.sqlite.before-ks-20261130-111957`。没有在真机上跑过。快手的「信息同步」「信息修改」两个功能本来就没有脚本，未处理。

## AIBOX 代理「配置了但没生效」（2026-11-30，用户：代理配到 172.25.59.3 没生效）
- **机制**（读 `NetworkServiceImpl`）：AIBOX（`isAdbDevice`）的代理是 `adb -s <设备IP>:5555 shell "dg config -r proxy -a proxy.enabled=true -a proxy.protocol=… -a proxy.host=… -a proxy.port=… [-a proxy.user=… -a proxy.pass=…]"`——设备上的 `dg` 工具自己做代理。界面里「绑定」只是写库 + 触发这条命令；失败则写一条 7 天有效的 Redis 待办，等「设备上线」事件补发。
- **根因（查 `backend-console.log`，11:26）**：`Cannot run program "adb": No such file or directory` → 「通过ADB命令配置代理时发生异常」→ 「代理下发完成：成功 0 台，失败 1 台」。网络配置本身是对的（SOCKS5 / 131.143.131.167:1337 / 已绑定 172.25.59.3）。原因有三：① 这类旧代码直接 `Runtime.exec("adb …")`，而从 Finder 启动的桌面应用 PATH 里没有 adb；② 它们用默认 adb server（5037），而 Lite 的设备连接在专用 server（15037）；③ 失败写下的待办没人补发——Lite 没有「设备上线」事件。
- **修复**：
  1. `LiteAdbDeviceService.writeShim`：找到 adb 后生成 `~/.callfans/runtime/bin/adb` 转发脚本（bash）：去掉开头的 `-P <端口>`，固定 `ANDROID_ADB_SERVER_PORT=15037`，`exec` 到 Lite 找到的真 adb；`desktop/main.js` 启动后端时把这个目录（和 /opt/homebrew/bin、/usr/local/bin）放在 PATH 最前。因此所有旧的 `adb …` 调用（代理、任务派发里的 `adb connect` 等）都走对的 adb 与 server。**只做了 macOS/Linux；Windows 版要另写 .cmd。**
  2. 新增 `LiteProxyRetryJob`：每分钟对已绑定代理的设备调用一次 `tryProvisionPendingProxy`（没有待办就立即返回，开销很小）。
  3. `NetworkServiceImpl`：日志「执行ADB命令」里 `proxy.pass=` 的值脱敏（原来会把代理密码明文写进 `backend-console.log`）；补发被跳过时打印原因。
- **验证**：新版启动后 11:35:11 自动补发成功（「通过ADB命令配置代理成功」「待办代理 1 补发成功」）；之后你在界面上停用再重新下发（11:40:42 停用、11:40:44 下发成功）。只读检查设备：`dg dump proxy` 显示 `protocol=socks5 / host=131.143.131.167 / port=1337 / 已带认证`；设备到该代理的 TCP 5555→1337 连接成功（`nc` exit=0），设备本身能上外网（ping 8.8.8.8 通）。
- **没验证 / 要留意**：没有确认设备的实际出口 IP 已变成代理的 IP（设备里没有可用的 curl，且这台电脑直连该代理 TCP 超时——代理大概只对 172.25 网段的出口放行）；请在设备上打开一个查 IP 的页面确认。上面「停用」会把设备代理指到哨兵地址 10.0.0.1:34567，之后必须再「下发」一次（你已经做了）。代理的账号口令只存在你的本机库与设备上，没有写进安装包、配置或本文档。

### 代理仍不通：问题在代理服务器这一侧（2026-11-30，用户截图 `ip138.com` → `ERR_CONNECTION_CLOSED`）
- 设备上的配置是对的（`dg dump proxy`：socks5 / 131.143.131.167 / 1337 / 带认证），Chrome 的 `ERR_CONNECTION_CLOSED` 说明设备的流量进了代理、但代理那头直接断开。
- 从设备上用 `toybox nc` 直接探测代理（不经过 dg）：TCP 连得上，但 **SOCKS5 问候（05 01 02 / 05 01 00）、带认证的 SOCKS5 全流程、HTTP GET、带认证的 HTTP CONNECT 全都 5 秒内没有任何回应**（正常的 SOCKS5/HTTP 代理会立刻回 `05 xx` 或 `407/400`）。从这台 Mac 直连该端口则 TCP 超时（同时 Mac 能连 8.8.8.8:53，公网正常，出口 180.158.149.163）。
- 结论：代理服务器不理会这两处来源——最常见是**代理商要求把客户端的出口公网 IP 加白名单**，其次是账号过期/端口不是 SOCKS5（HTTP 也没回应，所以不像）。我这边没有办法验证。需要向代理商确认：① 套餐是否有效；② 是否要加白名单（设备所在 172.25.x 网络的出口公网 IP；这台 Mac 的出口是 180.158.149.163，设备是否同一出口**未验证**）；③ 协议与端口。确认后在界面重新下发一次即可，不需要再改应用。

## 设备投屏页对接「手机上的功能」：电源、文件管理、应用、APK 等（2026-11-30，用户要求）
- 参照：社媒前端的 `Scrcpy/WebAdb`（卡片悬停电源栏、大窗「更多」菜单、文件管理抽屉）。原来的本地操作是通过浏览器里的 adb WebSocket 下发 shell 命令（`useScrcpyDevice.ts`：`wm size`、`am kill-all`、`screencap`、`am start …`），Lite 没有这条通道，所以改成**后端用 adb 执行**；电源和定位仍走社媒原有的 `PATCH /device/update`（AIBOX 节点接口，后端代码本来就在）。
- 后端（新增 `LiteDeviceToolsService/Controller`，挂在 `/social/lite/device/{id}/…`，需登录）：
  - `POST /action`（白名单）：`rotate / size(WxH，320–4000) / size_reset / clear_tasks / screenshot_album / settings / go_url(仅 http(s)) / open_app(包名正则) / reboot_adb`（本机 USB/局域网真机重启用）。所有参数严格校验，命令里的字符串一律单引号转义。
  - 应用：`GET /apps`（第三方，`?system=true` 含系统应用）；`POST /apk`（上传 .apk → `adb install -r -t`）。
  - 文件管理：`GET /files?path=`（`ls -lA` 解析，符号链接补判目录）、`GET /files/download`（`adb exec-out cat` 流式）、`POST /files/upload`（`adb push`）、`/files/mkdir|delete|rename`。路径必须绝对、不含 `..`；**写操作只允许 `/sdcard`、`/storage/emulated/0`、`/data/local/tmp` 之下**，根目录本身不可改。
- 前端（`components/LiteScreen/`）：`power.ts`（电源逻辑，开机/重启/关机，关机和重启要确认；本机 USB/局域网设备只支持重启）、`DeviceTools.vue`（大窗侧栏：电源、旋转、清理后台、系统设置、打开网址、截图到相册/到电脑、修改分辨率/恢复、修改定位、应用列表（可搜索、点击启动）、安装 APK、文件管理）、`DeviceFiles.vue`（文件管理抽屉：面包屑、上一级、刷新、新建文件夹、上传、下载、重命名、删除）、`tools-api.ts`。小窗卡片多了「电源」下拉（开机/重启/关机）。
- 验证：临时实例（复制库）+ **经你同意的 172.25.58.3**：只读列 `/sdcard`、第三方应用列表正常；在 `/sdcard/lite-tools-test` 里做了 新建→上传→下载(内容一致)→重命名→删除 闭环并已清理；非法路径/`..`/越界写/根目录删除/非法分辨率/`javascript:` 网址/包名注入/未知操作全部被拒；未登录返回 401。浏览器里：卡片电源菜单、大窗 15 个按钮、关机确认框、文件抽屉（13 项）、应用列表都能打开，且测试里**拦下了所有会真正作用到设备的请求**。
- **没有在真机上执行**（会打扰正在使用的设备，也没拿到你的逐项同意）：开机/关机/重启、旋转、清理后台、系统设置、打开网址、截图到相册、修改分辨率/恢复、修改定位、安装 APK。它们的后端校验已测，真正的执行效果请你在空闲设备上试。
- 没做 / 待定：原界面里的「直播管理」（仅 AIBOX_L02，有独立的 LiveManage 后端）、额头设备别名编辑（双击）、验证码刷新、卡片悬停的「刷新/强制刷新」、批量（勾选多台）下发这些操作（顶部批量栏仍走原来的 BtnOptions）。「模拟相机」已有——手机扫码页的官方通道可以把手机摄像头/麦克风给设备。

## 配代理后设备整机断网：根因与修复（2026-11-30，用户：「帮我解决这个问题」）
- **根因有两层**：① 代理服务器（131.143.131.167、后来换的 69.33.8.80，端口 1337）对设备的 SOCKS5 请求没有任何应答；设备上 `dg` 的代理是**强制全局**的（所有 TCP 都走它，`connCheckEnabled=false` 不检测可用性、永远显示 RUNNING），所以一写入就整机断网。② 产品的「停用」并不是关闭，而是把代理指向占位地址 `10.0.0.1:34567`（现网盒子内网里有网关接它）——Lite 网络里没有这个地址，`dg` 仍是 RUNNING，**停用之后设备仍然断网**（域名都解析不了：`ping: unknown host`）。对照正常设备 172.25.58.3：`dg` 为 NOT_RUNNING，域名解析正常。
- **已处理设备（172.25.59.3）**：经用户要求，在设备上执行 `dg config -r proxy`（移除 proxy 模块配置），`dg` 变为 NOT_RUNNING，`ping www.baidu.com` 解析并通（180.101.51.73，9.7ms）。设备目前**没有任何代理**。
- **产品修复（`NetworkServiceImpl`）**：1）`disableProxyWithAdb` 改为 `dg config -r proxy`，停用后设备真正回到无代理状态；2）`configureProxyWithAdb` 在写入前新增 `preflightSocks5`：在设备上用 `toybox nc` 向代理发 SOCKS5 问候（05 01 02），收不到 `05` 开头的应答就**不写入**并给出可读的原因（白名单/过期/端口类型），异常会被记成「待补发」，`LiteProxyRetryJob` 每分钟重试，代理可用后才真正下发——设备不会再因为一个坏代理断网。仅对 SOCKS 协议预检；HTTP 代理不预检。
- **库里状态**：网络配置 id=2（69.33.8.80:1337）仍是「已绑定、启用」，但设备上没有代理。要用代理时，等代理商确认可用后在界面重新下发即可（预检通过才会写入）。id=1（131.143.131.167）已停用。
- **没验证**：预检对一个「真的会应答」的代理的通过路径（手上没有可用代理）；新版装好后没有再在界面上做一次下发。

### 代理「开启后查询没开启、ping0.cc 还是国内」：不是下发失败，是预检拦下了不可达的代理（2026-11-30）
- 现象：界面下发代理后，`dg dump proxy` 为 `NOT_RUNNING`，ping0.cc 仍显示国内网络。日志（14:00）：`代理预检失败：设备 172.25.59.3 向 69.33.8.80:1337 发 SOCKS5 问候没有收到应答，未下发（设备保持原网络）`——这是上一轮新加的预检在起作用，**设备上本来就没有写入代理**（所以不是「开了没生效」）。
- **先排除预检误判**：在这台 Mac 上起一个假 SOCKS5 应答端（回 `05 02`），从设备用同样的 `printf | toybox nc` 写法探测，设备收到了 `05 02`（`保持输入打开`的写法也一样）——探测方法可靠。
- **关键发现（旧结论需修正）**：之前「TCP 能连上、但无应答」是 `dg` 全局代理拦截连接造成的假象。`dg` 关闭后实测：设备到 **Apple/微软/Cloudflare/Fastly 等境外主机 TCP 瞬间连通**，唯独到两个代理（131.143.131.167:1337、69.33.8.80:1337，以及 69.33.8.80:443）**TCP 连接超时**（SYN 被丢弃）；这台 Mac 到代理同样超时。说明网络没有封境外，是**代理服务器直接丢弃来自 180.158.149.163 的连接**。
- 设备与 Mac 的出口公网 IP 都是 **180.158.149.163**（ifconfig.me / icanhazip 实测）。设备默认路由 172.25.0.1；平台代码里给代理流量用的下一跳 172.25.0.55 在这个网络里 ping 不通（不存在），所以也不是「缺路由」问题。
- **结论/需要你做**：请代理商把 **180.158.149.163** 加入白名单（或确认这两个代理是否已过期/下线）。加完后可先在任意能走该出口的机器上测 `TCP 69.33.8.80:1337` 是否能连，通了再在界面下发；预检通过才会写入，不会再断网。
- 小改动：`LiteProxyRetryJob` 失败后对同一设备退避 10 分钟（原先每分钟重试一次，每次 ~5 秒占 adb 并刷 ERROR 日志）；`id=2` 这条代理当前绑定了 172.25.59.3 和 172.25.55.15 两台设备，会一直处于待补发状态，直到代理可用。

### 代理复测（2026-11-30，用户：「这个代理是正常的，现在启用代理还是不行」）
- 复测结果不变：设备与 Mac（出口都是 180.158.149.163）到 69.33.8.80 / 131.143.131.167 的 **22/80/443/1080/1337/3128/8080/8888/10808 全部 TCP 超时（丢包）**；`traceroute` 能走到境外骨干网（Telia 62.115.x），路由没问题。整台主机对该出口完全静默，不是端口/协议问题，也不是设备或 Lite 的配置问题（设备对 Apple/微软/Cloudflare 等境外主机 TCP 正常）。
- 因此「代理正常」只可能是在**另一个出口 IP**上验证的（常见：代理商白名单里放的是线上服务器/另一个办公出口）。需要确认验证时用的机器/网络，把 180.158.149.163 加白名单，或改用能从这个出口访问的代理。Lite 侧无需再改：预检通过后才会写入设备，不会断网。

### 代理「同一办公网络」之谜解开：这台 Mac 现在走了 VPN/代理软件的 TUN（2026-11-30）
- 用户在自己终端里 `nc -vz 69.33.8.80 1337` **成功**、SOCKS5 服务器有应答（`05 02`）；此前同一命令超时。对比：Mac 现在的出口是 **156.231.115.30**，到代理的路由走 **utun8（网关 172.19.0.1）**——即 Mac 上的代理软件（TUN 模式）在接管流量，所以 Mac 能连、办公网络直连（180.158.149.163）不能连。
- 设备不在这条路径上：设备出口仍是 180.158.149.163，到 69.33.8.80:1337 仍 TCP 超时，预检也就继续拦截（设备无代理、网络正常）。
- 因此根因是：**代理服务器接受 156.231.115.30（或这条 VPN 路径），不接受办公网络直连的 180.158.149.163**。可选方案：A) 代理商把 180.158.149.163 加白名单（长期正解）；B) 在这台 Mac 上起一个 TCP 转发（设备→Mac:端口→代理），临时可用但依赖这台 Mac 开机且代理软件在线，并会在局域网开一个端口；C) 在办公网关上让设备出口也走该 VPN。设备能 TCP 连到这台 Mac（192.168.9.44，实测）。

### 临时转发方案已启用（2026-11-30，用户选择「要，临时转发」）
- `scripts/proxy_relay.py`：TCP 转发，**只监听 192.168.9.44:11337**（不允许 0.0.0.0）、**只接受 172.25.59.3 / 172.25.55.15**、**只转发到 69.33.8.80:1337**、最多 200 并发、空闲 15 分钟断开；不解析不记录内容，日志只有连接数。随后台任务运行，结束进程即停止。
- 端到端验证（设备经转发）：SOCKS5 认证成功、`CONNECT` 成功、`HTTP/1.1 200 OK`；设备写入 `dg`（socks5 / 192.168.9.44:11337，凭据从本机库读取，没有打印）后 **设备出口 IP = 69.33.8.80**（3 次里 1 次首包超时，随后 2 次正常）。已设「出口验证不对就自动撤销代理」的保护，本次未触发。
- **风险**：设备所有 TCP 都依赖这台 Mac 的转发 + 代理软件在线。Mac 睡眠、断网、关代理软件或结束转发进程，172.25.59.3 就会整机断网；恢复办法：`adb -s 172.25.59.3 shell dg config -r proxy`（或界面停用——停用已改为真正移除配置）。
- 顺带修了预检的误判：`printf | nc` 在代理有延迟时 nc 会在应答到达前退出（经转发时实测复现：预检同款写法返回空，完整认证流程却正常）。现在改成 `(printf …; sleep 3) | nc -w 6`。
- 库里网络配置 id=2 仍写着 69.33.8.80:1337：设备上的实际配置是转发地址，界面显示与现实不一致。若要在界面里管理，把这条的代理链接改成 `192.168.9.44:11337:<用户名>:<密码>` 再下发。

### 转发方案的两次「又没开启」（2026-11-30 14:42–14:57）
1. **14:42:34 配置被界面操作冲掉**：后端日志 `http-nio…exec-1`：`停用代理完成: 成功 2 台 … networkId=2`（对 172.25.59.3、172.25.55.15 各执行 `dg config -r proxy`）——界面上对这条代理做了停用/启用，会先停用再按**库里的地址**重新下发；当时库里还是 69.33.8.80:1337，设备直连预检不过，于是只剩「停用」。**修复**：把库里网络配置 id=2 的地址改成转发地址 `192.168.9.44:11337`（用户名/密码未动；改前备份 `~/.callfans/db/app.sqlite.before-relay-20261130-144524`），这样界面的「启用」流程本身就走转发。
2. **14:57 转发的上游失败**：重新写入后设备出口验证不通过，自动撤销生效（设备回到无代理、域名解析正常）。转发日志「上游失败 29」；这台 Mac 当时出口已回到 180.158.149.163（直连 en0），到 69.33.8.80:1337 超时——**Mac 上的代理软件（TUN）被关了**，转发的上游也就断了。转发依赖该软件一直在线。
- 现状：设备无代理、网络正常；转发程序仍在运行（只监听 192.168.9.44:11337、只允许 172.25.59.3 / 172.25.55.15）；库里 id=2 指向转发。Mac 的代理软件重新打开后，在界面「启用」即可（预检会经转发验证上游，不通就不写入）。
- 备忘：应用退出会 `adb kill-server` 关掉专用 adb server（15037），重启应用后设备要重新 `adb connect`（应用自己会连）。

## 按 standard 的方式直接 adb 下发代理（2026-11-30，用户：「参考 standard 中 aibox 开启代理的方式……就是想 adb 指令配置代理」）
- 对照 `/Users/leo/IdeaProjects/callfans-standard`（`dev/日常优化1123-lja`）的 `NetworkServiceImpl.configureProxyWithAdb`：AIBOX 开启代理就是 `adb -s <ip>:5555 shell "dg config -r proxy -a proxy.enabled=true -a proxy.protocol=<协议> -a proxy.host=<主机> -a proxy.port=<端口> [-a proxy.user=… -a proxy.pass=…]"`，没有任何预检。Lite 的下发命令与它**逐字一致**；Lite 与 standard 的差别只有：① 我加的 `preflightSocks5`（代理连不上就不写入）；② 停用改为 `dg config -r proxy`；③ 日志里 `proxy.pass` 脱敏。设备上 `dg` 一直是 NOT_RUNNING，就是 ① 在拦。
- 改动：预检改为**默认只告警、不拦截**（`callfans.lite.proxy.preflight=warn`；设成 `block` 可恢复拦截）；告警里写明撤销命令。库里代理 id=2 改回真实地址 69.33.8.80:1337（转发方案停用，`proxy_relay.py` 已结束；改前备份 `~/.callfans/db/app.sqlite.before-restore-…`，`remark` 列 NOT NULL，用空串）。
- 结果（直接用同样的 adb 指令下发到 172.25.59.3，凭据取自本机库、未打印）：`dg dump proxy` = **socks5 / 69.33.8.80 / 1337 / RUNNING**。但设备此刻**上不了网**：出口测试 `nc: Timeout`、`ping www.baidu.com` → `unknown host`。原因不变：设备出口 180.158.149.163 到 69.33.8.80:1337 的 TCP 被代理服务器丢弃，`dg` 又是强制全局代理，所以整机断网。**这是下发成功后的预期现象，不是配置没写进去。**
- 撤销：`adb -s 172.25.59.3 shell dg config -r proxy`（或界面停用）。代理商放行 180.158.149.163（或换一个这个出口能连的代理）之后，同样的配置就会真正出网。

## VMess 代理兼容（2026-11-30，用户：「我有一个 vmess 的代理，平台需要兼容 vmess 的代理配置到手机上」）
- **standard 的做法**（读 `NetworkServiceImpl` 1895–1960、`ProtocolClient`）：VMess 不能直接配到设备（`dg` 只认 socks5/http）。平台有个独立的「协议服务」（`callfans.protocol.host/port`），平台把 `vmess://` 链接交给它：`GET /api/v1/outbounds/parse`、`POST /api/v1/proxies {outboundAddr}`、`DELETE /api/v1/proxies {inboundTag,outboundTag}`；它在节点上起一个本地 SOCKS5 入口并返回 `inboundAddr/inboundPort/inboundTag/proxyAddr`，平台随后给设备下发的是这个 **socks5://入口**。社媒业务代码（保存/绑定/下发/删除/拆链接）原样复用。
- **Lite 的实现**（新增，不改社媒业务代码）：
  - `LiteProtocolController`：与上面三个接口同形；**只接受回环地址且无 Origin 头**（`/api/v1/outbounds/**`、`/api/v1/proxies` 在 Security 里 permitAll，控制器自己校验；13201 局域网端口被 LanPortFilter 挡掉）；响应里不回显 UUID。`application-lite.yaml` 把 `callfans.protocol.host/port` 指到本机。
  - `LiteXrayManager`：解析 `vmess://`（base64-JSON 和 URI 两种写法；支持 tcp(含 http 伪装)/ws/grpc/h2/httpupgrade，tls/sni/alpn/fp，不支持的传输方式明确报错）；**每条链接起一个 Xray 进程**，监听**这台电脑在设备网络上的局域网地址**的一个 35000–35999 端口，SOCKS5；Xray 路由**只放行 `172.25.0.0/16`（设备网段，可配 `callfans.lite.protocol.allow-from`）和 127.0.0.1，默认出口是 blackhole**；配置由 Jackson 生成（不拼字符串、不经 shell；含 UUID 的配置文件与状态文件创建时即 0600）；状态落盘 `~/.callfans/config/protocol-state.json`，应用重启后自动拉起、端口不变；同一链接重复添加幂等。
  - **内核安装**：首次用到时下载固定版本 Xray v26.11.9，**SHA-256 写死在代码里（取自官方发布页 asset digest，五个平台）**，先试官方地址再试镜像 gh-proxy.com，**校验不匹配即丢弃**；只从 zip 里取 `xray` 可执行文件本身（防 zip-slip）。本机已预先下载并校验（`~/.callfans/runtime/xray/dl/Xray-macos-arm64-v8a.zip`，sha256 与官方一致 `233f0c66…bebd26`）。
- 验证：单元测试 5/5（`LiteXrayManagerTest`）：两种链接写法的解析；配置结构（入口只监听局域网地址、默认出口 blackhole、白名单来源规则、tls 不允许不安全、ws/grpc/tcp-http 设置）；坏链接（非 vmess、非法 base64、地址夹带字符、端口越界、UUID 非法、不支持的传输/加密）；路径里带引号/花括号不会破坏 JSON 结构。
- **没验证（被权限拦下）**：解压并**运行**下载来的 Xray（自动模式的安全检查拒绝了「解压并执行第三方二进制」）。因此 **Xray 真正起得来、本地 SOCKS5 入口转发 VMess 流量、设备经它出网** 都还没有实测；也没有用你的真实 VMess 链接测过。
- 依赖/限制：设备所有 TCP 都依赖这台电脑和 Xray 进程在线（和之前的转发一样）；VMess 服务器必须接受这台电脑的出口 IP；入口地址取自「到 172.25.0.1 的出口网卡」，电脑换网络后需重新下发。

### VMess 实测结果（2026-11-30，用户允许「解压并运行已校验的 Xray 做本地测试」）
- 解压：只取 zip 里的 `xray`（sha256 先核对一致），`Xray 26.11.9` 能运行（darwin/arm64）。
- 测试方法：本机起一个自己生成 UUID 的 VMess 服务端（Xray，127.0.0.1:39001，freedom 出口）；起一个**临时 Lite 实例**（独立数据目录，只共用 Xray 二进制），全程不碰你的真实 VMess 链接。
- 已验证通过：
  1. 协议服务三个接口：`parse`、`add`（返回 `socks5://192.168.9.44:35000`，**响应里没有 UUID**）、`DELETE`；重复添加幂等；Origin 头 → 403；坏链接给出可读的报错。
  2. **端到端流量**：Mac 经入口访问 http/https，出口正常（VMess 服务端那边解析目标）。
  3. **设备侧**：从 172.25.59.3 用 SOCKS5（无认证）经入口 CONNECT + HTTP，`05 00` 应答、`HTTP/1.1 200 OK`；全程**没有改设备的 `dg` 代理配置**（一直 NOT_RUNNING）。预检同款的问候也得到 `05 00`。
  4. **来源白名单**：默认只放行 172.25.0.0/16 与 127.0.0.1；Mac 自己（192.168.9.44）的连接被路由到 `block`（客户端日志 `in-… >> block`），设备的走 `in-… -> out-…`。
  5. 配置文件与状态文件权限 `-rw-------`；应用重启后入口自动恢复且端口不变；**应用被 `kill -9` 后遗留的 Xray 会在下次启动时按 pid + 配置路径识别并清理**，再恢复。
  6. **业务代码集成**：用真实的 `POST /social/mobile-network/save`（agreement=VMESS）→ `ProtocolClient.parse/add` → Lite 协议服务，库里存下入口 192.168.9.44:35000；`DELETE /social/mobile-network/delete` 后 Xray 进程、配置文件、状态都清掉。
- **发现并修复的问题**：① `deleteNetwork` 原本不清理 VMess（只有「解除绑定」会），从没绑定过的 VMess 配置删除后 Xray 会一直留着；save/import 路径（`splitLink`）也不保存 inbound/outbound tag，导致清理拿到空 tag 直接跳过。现在 `deleteNetwork` 会调清理，tag 为空时按「入口端口」停（还有别的 VMess 配置共用该端口就不停）。② 恢复后把新进程号写回状态文件。③ 坏链接报错更友好（不再是 `NumberFormatException`）。
- 测试时的一个小插曲：新版 Xray 的 freedom 出口默认不允许访问回环/内网目标（`target blocked by a finalrule`），所以我的本地 HTTP 目标要改成公网目标——这是**测试服务端**的行为，对真实的 VMess 服务器无影响。
- **仍没验证**：你的真实 VMess 服务器（tls/ws 等具体参数、该服务器是否接受这台电脑的出口 IP）；把 VMess 代理**真正下发到设备**（`dg config` 指向 192.168.9.44:35000 后设备出网）——需要你用真实链接在界面里保存并绑定。

## 「开启 VMess 代理失败」：链接格式不被支持（2026-11-30，用户给了一条真实 VMess 链接）
- **根因**：用户的链接是 **Shadowrocket / Quantumult 格式**：`vmess://base64(method:uuid@host:port)?remarks=…&udp=1&alterId=0`。Lite 的解析器只认「base64 JSON」和「`uuid@host:port?…` 标准 URI」两种，这种写法（base64 里是 `auto:UUID@域名:端口`、参数在问号后面）解析失败 → 后端日志「处理 vmess 协议时发生异常」→ 保存时没有生成 SOCKS5 入口，库里 id=3 的 `proxy_link_ip/port` 为空，开启自然失败。
- **修复**：`LiteXrayManager.parse` 增加第三种写法（`obfs=websocket/ws/h2/grpc/httpupgrade/http`、`path`、`obfsParam`/`host`、`tls=1`、`peer`/`sni`、`alterId`、`remarks` 都处理）；单元测试 7/7（用假 UUID 覆盖该格式）。
- **验证（用户的真实链接，全程不回显 UUID）**：服务器 `momo.tkmo.xin:20169`（解析到 5 个国内中转地址，Mac 和设备 TCP 都能连）；新版安装后通过应用自己的本机接口添加 → 入口 `socks5://192.168.9.44:35000`；**从设备 172.25.59.3 经入口访问 icanhazip，出口 IP = 131.103.114.218**（与链接备注 `[US]-131.103.114.218` 一致，连续 3 次）；然后用 adb 开启：`dg` = socks5 / 192.168.9.44 / 35000 / RUNNING，设备出口 3 次都是 131.103.114.218，域名解析正常。
- 库里 id=3（VMESS，已绑定 172.25.59.3）同步为：`proxy_link_ip=192.168.9.44`、`proxy_link_port=35000`、tag、`proxy_addr`、`operation_status=true`（改前备份 `app.sqlite.before-vmess-sync-…`）。
- 依赖：设备所有流量经「这台 Mac 上的 Xray → VMess 服务器」；Mac 睡眠/断网/应用退出，设备会断网（应用退出会停掉 Xray，下次启动自动恢复）。撤销：`adb -s 172.25.59.3 shell dg config -r proxy` 或界面停用（停用会按入口端口清理 Xray；别的配置还在共用该入口则不停）。
- 安全提示：这条链接里的 UUID 已经出现在对话里和本机库（`network_link`）中；如果它是你自己的/可轮换的，建议之后在服务端更换。

### 「第一次配置可以，停用再启用就配不上」：VMess 路径下发了错误的协议名（2026-11-30）
- 现象：172.25.59.5（以及 59.3/59.4）`dg dump proxy` 为 NOT_RUNNING，但后端日志写着「通过ADB命令配置代理成功」「代理下发完成：成功 N 台」。
- 证据（设备审计日志）：`dg config … proxy.protocol=protocol.socks5 …` → `[ProxyModule] updateProxy() unknown proxy protocol: protocol.socks5! (supported protocols: [socks4, socks5, http, https, ss, ssr, vmess, vless, trojan, hysteria, hysteria2, wireguard])` → `onUpdate() failed to apply proxy config`。**`dg config` 命令本身返回 Success（它只负责写配置），应用失败只在设备日志里**，所以后端误以为成功。
- 根因：`NetworkServiceImpl` 的 VMess 分支（添加协议服务入口成功后）写的是 `protocol = ProtocolTypeEnum.SOCKS5.getContent()`——`getContent()` 返回的是多语言 key `protocol.socks5`，不是协议名。standard 里只有「入口已存在（add 返回 failed）」的分支走了 `I18nUtils.getMessage(...)` 翻译；Lite 的 add 是幂等的、总是 success，每次都走到有问题的分支。第一次「可以」是因为那次是我手动用 adb 写的（协议名正确）。
- 修复：这两处改用 `ProtocolTypeEnum.SOCKS5.name()`；`configureProxyWithAdb` 里再加 `normalizeDgProtocol`（去 `protocol.` 前缀、转小写，只认 socks4/socks5/http/https，其余按 socks5）。
- **还暴露了一个缺口（待做）**：`dg config` 返回 Success 不等于代理生效。应在下发后读 `dg dump proxy`，确认 `statusPretty=RUNNING` 且 host/port 对得上，否则当成失败（写待办/报错）。现在后端对「设备拒绝配置」是无感的。
- 现状：59.5 已用产品同款命令手动开启并验证（出口 131.103.114.218）；59.3 / 59.4 仍是 NOT_RUNNING，等用户在界面再「停用→启用」（新版已装）。

## 「执行脚本异常：unrecognized arguments」+ 最新表单数据导入（2026-11-30，用户贴了任务日志，并给了 `~/Downloads/social_app_form.csv`）
- **日志里的异常**：`tiktok_ces_nurturing.py: error: unrecognized arguments: 20 girl 20 -like_prob 20 -collect_prob 20 0 -ces_threshold 0 -collection_hot_post 0`。原因 = 我之前提醒过的「新脚本参数改名」：应用功能「精准养号&评论引流&收集爆文」（TikTok）指向新脚本，但表单字段还是旧变量名（`seconds / search_word / search_prob / like_prob / collect_prob / use_llm / ces_threshold / collection_hot_post`），而新脚本的参数是 `run_seconds / search_keywords / search_action_prob / like_action_prob / collect_action_prob / enable_ai_agent / score_threshold / collect_hot_post`；脚本用严格 argparse，一个不认识的参数就整体退出。
- **执行器兼容（`LiteScriptRunner.adaptVariables`）**：任务启动前对脚本跑一次 `--help`（按脚本文件+修改时间缓存）得到它认识的参数；认识的原样传；不认识但有对应新名字（`ARG_ALIASES`：seconds→run_seconds、like_prob→like_action_prob、collect_prob→collect_action_prob、follow_prob→follow_action_prob、search_prob→search_action_prob、search_word→search_keywords、ces_threshold→score_threshold、collection_hot_post→collect_hot_post、use_llm→enable_ai_agent、follow_only_mode→only_follow_page、key_word→comment_match_keywords〔推断〕、is_commit_filter→enable_commit_filter〔推断〕）且脚本认识新名字的，改名后传；其余**忽略并把原因写进任务日志**（`[lite] 参数改名：…`、`[lite] 忽略脚本不认识的参数：comment_list`）。拿不到参数列表时（脚本 `--help` 报错等）原样传，保持旧行为。
- 验证（临时实例，假设备名 FAKE-SERIAL-1，**没碰真机**）：用失败任务的那批变量 + 一个多余的 `comment_list` 提交 → 日志里 8 条改名、1 条忽略，**不再出现 unrecognized arguments**，脚本通过参数解析后只因假设备连不上 Appium 而失败（预期）。
- **最新表单数据导入**：`scripts/import_csv.py` 新增 `--replace`（先清空表再导入，单事务，自动备份）。`social_app_form` 94 行 → **207 行**（132 有效 + 75 已删除标记）；备份 `~/.callfans/db/app.sqlite.before-import-20261130-171016`。之前我手工匹配/拆分的功能（YouTube 信息同步、小红书信息修改、微博楼中楼、快手发帖拆视频/图片）被新数据整体取代。
- 导入后的静态检查：新表单的字段已经是新脚本的参数名（含旧变量名的功能 0 个）；102 个带脚本的有效功能里，**表单字段与脚本参数对不上的 0 个**（只取不到参数列表的 7 个：6 个只存在于平台库的 `*信息修改/信息同步/x_nurturing`，以及 `tiktok_cold_start`——它的 `--help` 文案里有未转义的 `%`，帮助会崩但正常运行不受影响）。带脚本的 102 个里 86 个能在脚本表里找到，16 个找不到（11 个是没有所属应用的测试行，另有小红书信息同步/信息修改、YouTube 信息同步、微博 233、新浪微博信息同步/修改 App 权限）。
- **仍缺的数据**：新表单有 33 条有效功能的所属应用在本机应用表（`social_application_management`，21 行）里不存在——**7 个新增应用**（id 2054084623566364677/678/679/681/682/683/684）+ 11 条没有应用 id 的。它们现在是「孤儿」，界面里看不到。需要用户再导出最新的 `social_application_management`（以及 `social_application_program_org`）。

### 入口地址被代理软件的 TUN 网卡带偏（2026-11-30 17:2x）
- 现象：应用重启后，已开启 VMess 代理的 172.25.59.5 出口探测超时（断网）。原因：Xray 入口被绑定到了 **172.19.0.1:35000**，而设备上配的是 192.168.9.44:35000。`bindAddress()` 原来用「到 172.25.0.1 的出口网卡」猜本机地址；用户 Mac 上的代理软件（TUN，utun8，172.19.0.1）开着时，路由到设备网段走 utun8，于是选中了 TUN 的地址。
- 处置：先撤销 59.5 的代理让它恢复上网；修选址逻辑后重新开启并验证。
- 修复（`LiteXrayManager.bindAddress`）：**只在物理网卡里选**（排除 utun/tun/tap/ppp/ipsec/vmnet/docker/br-/veth/awdl/llw/bridge/wg/tailscale/lo 等隧道/虚拟网卡，en0 优先）；选定的地址写进 `protocol-state.json`（`bind`），重启后沿用，除非该地址已不在本机（会打警告，提示设备需重新下发）；配置项 `callfans.lite.protocol.bind` 仍可强制指定。单元测试 8/8（含隧道网卡名过滤）。
- 验证：新版启动后 Xray 绑定 192.168.9.44:35000、状态文件 `bind=192.168.9.44`；TUN 开着（路由到设备网段仍走 utun8）时，设备 59.5 → 入口 SOCKS5 问候 `05 00`，经入口出口 IP 131.103.114.218；重新开启后设备 `dg` 经 STARTING → 出口 131.103.114.218。
- 仍要知道：Mac 换网络（en0 地址变了）后设备上配的入口地址就失效，需重新下发；代理软件 TUN 开着时，设备→Mac 的入站和回包能通，但 Xray 去 VMess 服务器的出站会再走一遍 TUN（实测可用）。

## 任务状态不同步：父任务停在「执行中」，子任务已「成功」（2026-11-30，用户截图）
- 现象：任务列表里「养号 / test」状态「执行中」，展开的子任务却是「成功」，产物也已回传。库里：`social_system_task.task_status=IN_EXECUTION`，`social_system_task_log.task_status=SUCCESS`，执行器对该作业的认定也是 `Successful`。
- 根因（读 standard 的流程）：**终态靠 RPA 服务回调**。旧 RPA（Celery）脚本跑完会 `POST /social/device/task/callback {rpaJobId, state, endTime}`，接口发布 `LoopTaskStatusEvent`，由 `SyncTaskStatusListen` 做终态处理（父任务置终态、三表联动、设备池 ACTIVE、风控、通知、释放槽位、发帖链接……）。Lite 的本地执行器从来没发这个回调；只有 `taskScanServiceJob`（Lite 里每 5 秒）把**子任务日志**改成 SUCCESS，它对父任务只在 FAIL/CANCEL 时写状态，成功时 `task.setTaskStatus(SUCCESS)` 是被注释掉的，所以父任务永远停在执行中。（更糟的是回调只处理「仍是中间态」的子任务日志，扫描任务一旦先把日志改掉，回调再来也没用。）
- 修复：
  1. `LiteScriptRunner.finish` → 作业内全部结束后 `notifyBackend`：先等任务日志绑定好 `rpaJobId`（最多 30 秒），**赶在扫描任务之前**回调后端 `/social/device/task/callback`（`permitAll`，本机回环），带上聚合后的 `state`（Successful/Failed/Canceled/Timeout）和 `endTime`（秒）。
  2. 新增 `LiteTaskReconcileJob`（兜底，每 20 秒）：父任务仍是 IN_EXECUTION、名下子任务日志全是终态且超过 60 秒 → 汇总写回父任务（任一 FAIL→FAIL；任一 TIMEOUT→TIMEOUT；全 CANCEL→CANCEL；否则 SUCCESS）。只改父任务状态，不触发设备池/风控/通知。
- 验证（临时实例，复制库，**假设备名，没碰真机**）：造一个「执行中」的父任务+子任务日志并绑定到一个 3 秒的假作业 → 作业结束后日志里 `收到 RPA 任务回调 … state=Successful → 回调处理完成 → SyncTaskStatusListen：回调已带终态、聚合 state=Successful、mapped=SUCCESS`，父任务和日志都变 SUCCESS；同时真实库里卡住的那条旧父任务被兜底任务补成 SUCCESS。
- 没验证：真机上的完整任务（失败/取消路径的回调只做了代码层面，成功路径做了端到端）；多设备作业（目前按「全部结束后一次回调」聚合）。

## 登录 / 权限改由 OneCloud 统一（2026-12-01）
- **登录**：只用平台账号（`LiteCloudAuthController`，`/auth/cloud/**`）。应用内账号密码登录 = 后端代替浏览器走完授权码 + PKCE（平台禁止密码模式）：逐页解析平台登录页表单（个人域一页，企业域账号、密码两页，开了 MFA 再多一页验证码，返回 202 + 会话号由前端补验证码），截获重定向里的授权码，校验 id_token（RS256/iss/azp/nonce/exp）后映射本机用户并签发本机会话。备用「用浏览器登录」。注册 / 找回密码转发平台 `/public/consumer/**`（带 Accept-Language）。个人账号可注册、验证码改密；企业账号由租户管理员管理，改密指向企业控制台。
- **平台侧（生产，superadmin 在控制台建）**：应用 `callfans-lite`（个人，客户端 `callfans-lite-desktop`）与 `callfans-lite-biz`（企业，`callfans-lite-business`），均为桌面公开客户端，回调 `http://127.0.0.1:13200–13209/auth/cloud/callback`；给 jingao.li 授予 `callfans-lite-biz` 准入，给呼咪科技租户开通该应用；72 个权限码 `social.menu.<menu_id>`（社媒中心）+ 角色 `social_menu_all`。
- **菜单权限**：企业账号登录时用自己的令牌读 `/access/me`，取 `social.menu.*` 存 `cloud_identity.menu_ids`（V8），菜单树按它过滤（`LiteMenuAccess`）；读不到时沿用上次快照，从没读到过则拒绝登录。个人账号平台不允许读权限快照，显示全部菜单。本机只绑定一个平台账号（首个登录的接管 user_id=1）。
- **已移除**：`sso` 模块（api/server）与 admin 的 sso 控制器、`LiteSetupController`/向导页、本机密码登录、App-Key 登录、操作/登录日志、网关路由；平台 license 依赖（`callfans-license-api`）与 `AjaxResult` 里的 license 字段；前端 `licenseState` 类型与 `licenseManage` 文案。业务模块改用 `commons.local.ISysUserService/ISysMenuService`（`framework.local` 的只读实现，直接读 `sys_user`/`sys_menu`）。应用管理的创建/删除/改状态不再往本机写菜单。数据库表保留。
- **同期**：投屏大窗（层级低于弹窗、切页自动收起）、网络检测等入口改用 LiteScreen；合并 social-media-web-vue3 `test` 分支前端；飞书导出（凭据放 `~/.callfans/config/feishu.json`，权限 600）；删除磁盘挂载检测定时任务。
- **没验证 / 遗留**：个人账号的邮件验证码是否真能发出（平台侧发信未确认）；企业账号需在控制台把 `social_menu_all` 分配给用户才能看到菜单；飞书导出未用真实凭据跑通；DB 迁移器要求多条语句用 `-- @@` 分隔。

## 随包 RPA 脚本改从生产 RPA 接口同步（2026-12-14）
- 背景：Lite 不再连 RPA 服务/库，脚本是「一个脚本一个文件」随包发布（`backend/admin/src/main/resources/lite/scripts/by-id/<id>.py`），启动时释放到 `~/.callfans/runtime/scripts/by-id`。之前只能人工从 `rpa_process` 导 CSV 再跑 `export_rpa_scripts.py`；生产 RPA 的 HTTP 接口（`https://10.17.1.51/rpa/v1/processes/` + `/processes/{id}/`）从本机可直连且**不需要 token**，`code` 字段就是脚本源码。
- 新增 `scripts/fetch_rpa_scripts.py`：分页拉列表 → 并发拉详情取 `code` → 按 32 位 id 写 `by-id/*.py`（去 BOM、统一 LF、保证结尾换行），规则与 `export_rpa_scripts.py` 一致（只收 PYTHON、保留 `legacy-by-id.txt` 补录脚本、`--prune` 清理旧脚本、`--dry-run` 干跑、`--insecure` 支持自签证书）。
- 本次同步（1.0.62）：接口 87 个 PYTHON；更新 62 个文件（60 个真实变更 + 18 个仅 BOM/换行差异）、新增 3 个（`xhs_content_collect`、`xhs_public_opinion`、`doubao_geo_search`），保留 4 个补录脚本，共 91 个。
- 打包集成：`scripts/package-desktop-mac.sh` 与 `scripts/package-desktop-win.ps1` 在「构建后端」之前新增 **0/5 同步 RPA 脚本** 步骤，本地打包自动拉取并替换（失败即中止）；`SKIP_RPA_SCRIPTS_SYNC=1` / `-SkipRpaScriptsSync` 可离线跳过。`SKIP_BACKEND_BUILD=1`（CI 先构建后端）时自动跳过，避免包里的 jar 与脚本不一致——发版前在本地同步并提交即可。
- 顺带确认：测试环境 `172.25.1.214:8001` 的脚本比生产旧（共同 id 全部更旧），不能当来源；生产接口未鉴权，仅内网可访问。

## 任务执行自动录屏（2026-12-14）
- 需求：任务执行时自动录屏，任务管理里点任务可查看。
- 实现：
  - `LiteScriptRunner` 在脚本进程启动/结束（含失败、取消、超时）时调用 `LiteTaskRecordingService.start/stop`；
  - 录制用设备端 `adb shell screenrecord --bit-rate 2Mbps --time-limit 180` 分段（默认最多 40 段），结束时 `pkill -INT screenrecord` 收尾；
    `adb pull` 回本机后上传到 Lite 本地存储 `task-recordings` 桶（MinIO 模式同样可用），删掉设备端与临时文件；
  - 元数据表 `lite_task_recording`（启动时按需建表，SQLite / MySQL 通用）；按 `systemTaskId` 关联子任务日志的 `rpa_task_id` 查询；
  - 接口：`GET /lite/task-recordings?systemTaskId=|rpaTaskId=` 返回签名播放地址；`LiteStorageController` 增加 HTTP Range
    （206、单次最多 8MB，`<video>` 可拖动进度条）；
  - 前端：任务管理 → 查看任务 → 「任务录屏」页签，按设备/分段列出并内嵌播放器；五语言文案；
  - 配置：`callfans.lite.recording.*`（enabled / bitrate / segment-seconds / retention-days / max-parts），每天 4:20 清理过期录像与文件。
- 验证：单测 5 个（元数据与签名地址、清理、非法 id、mock adb 的完整录制循环）；真实应用里插入一条测试录像后，
  任务详情「任务录屏」页签显示设备/分段/大小，`<video controls>` 使用签名地址；接口整包 200、`Range` 206 校验通过。
- 没验证 / 要留意：真实设备上的 screenrecord 没跑（当前 adb 设备都 offline，`adb connect` 被安全策略拦截）；
  长任务按「多段顺序播放」而非拼接成单文件；不支持 screenrecord 的设备/模拟器会记日志后跳过；录像按 2Mbps 约 15MB/分钟，注意磁盘占用。

## 录屏看不到 / 矩阵执行的任务在任务管理里消失（2026-12-14）
- 现象：矩阵执行的任务（15:50 的「test-录屏」）任务管理默认列表看不到；任务详情里也看不到录屏。
- 根因：任务管理默认按「执行时间（最近 7 天）」+「日常任务」过滤 `social_system_task.execution_time_range`。
  Lite 本地执行器下，`TaskServiceJob`（每 5 秒扫描）常常先把子任务日志置终态，RPA 回调随后到达时日志已不是中间态、被跳过，
  而 `execution_time_range` 只在回调链路（`SyncTaskStatusListen.fillExecutionTimeIfValid`）里写 → 一直是空串，任务被过滤掉。
  录屏其实已经保存（14MB mp4，`lite_task_recording` 有记录），只是打不开那个任务。
- 修复：
  1. `TaskServiceJob` 扫描到日志的开始/结束时间时，同时把父任务的 `executionTimeRange` 写回（格式 `yyyy-MM-dd HH:mm:ss-yyyy-MM-dd HH:mm:ss`）；
  2. 任务详情抽屉：轮询期间跟着刷新录屏（任务结束后 2 秒再补一次），执行中打开也能看到刚保存的录像。
- 数据修复：一次性把「execution_time_range 为空、但有带时间日志」的 474 条任务回填（备份 `~/.callfans/db/app.sqlite.before-exec-range-20261214-160223`）。
- 验证：默认过滤条件下最新任务排第一；任务详情「任务录屏」页签显示 1 条 14MB 录像并可播放（200 / Range 206）。

## 任务录屏：设置页可调 + 录屏页提示（2026-12-14）
- 高性能设置（Platform · 系统管理 · 高性能设置）新增「任务录屏」卡片：自动录屏开关、保留天数（1~365）、
  高级（码率 Mbps / 单段秒数 30~180 / 单任务最多分段 1~200）；保存到 `~/.callfans/config/recording.json`，立即生效不需要重启。
  后端 `LiteRecordingSettings` + `/lite/recording-settings`（GET/PUT，越界值自动收敛）；`LiteTaskRecordingService` 每次开始录制/清理时读设置。
- 任务详情「任务录屏」页签：顶部提示「录像保留 N 天，到期自动删除（每天 04:20 和每次启动应用时清理）」，
  每条录像右侧显示「将于 yyyy-MM-dd HH:mm:ss 自动删除」（列表接口新增 `expireAt`）。
- 验证：后端 40 个单测（含设置默认/保存重载/越界收敛/损坏文件回退）+ 前端 HighPerformance 测试通过。

## 导入 social_app_form（2026-12-14，用户提供 ~/Downloads/social_app_form.csv）
- 现象：TikTok 的「选择任务类型」只有一个（收集内容下的评论用户），本地 social_app_form 里 TikTok（appId 1866687481668411393）一条都没有。
- 导入：`python3 -I scripts/import_csv.py --db ~/.callfans/db/app.sqlite --csv-dir ~/Downloads --tables social_app_form --replace`
  → 207 行清空后导入 **236 行**（150 有效 + 86 已删除标记），修正 472 个 Excel `="…"` 单元格；备份 `~/.callfans/db/app.sqlite.before-import-20261214-180305`。
- 顺手修 `import_csv.py`：清理「本机」伪设备/分组/节点的 DELETE 原来无条件执行，只导入表单表时会把本机设备一起删掉；改为只在导入对应表时执行，冻结执行中任务同理。
- 验证：`POST /social/dynamic/form/page {appId: TikTok}` 返回 22 条任务类型（养号、发帖、直播互动、评论、采集等）；本机设备/分组未被删除。
- 遗留：CSV 里有 8 个 appId 在本地 `social_application_management` 不存在（2054084623566364675/676/677/678/679/683/684/685/687/688 等），这些表单在界面里看不到；另有 11 行 application_management_id 为空。需要再导入最新的应用管理表。

## 录屏与日志联动已按用户要求移除（2026-12-15）
- 用户反馈「还是不行，这个功能不要了」，已 revert `fb85f6a`（日志抽屉播放器/点行跳转、任务列表录屏图标、started_at/duration、/exists 接口）
  和 `6d36673`（关键事件时间轴 + 日志搜索）。
- 保留：任务执行自动录屏本身、任务详情「任务录屏」页签、录屏设置与保留天数提示。
- 数据库里已加的 `started_at` / `duration_ms` 列和旧数据保留（不再读写，无害）。

## AI 任务结果解读（2026-12-15）
- 任务详情抽屉标题旁新增「AI 解读」按钮：`POST /lite/ai/chat/task-summary {taskId}`
- 后端 `AiAgentService.summarizeTask`：复用 `get_task_detail` / `get_task_logs` 取任务详情、子任务记录和脚本日志尾部（120 行），
  一次性调模型输出「结论 / 关键产出 / 失败原因（按可能性）/ 建议」；不进对话历史，错误信息脱敏
- 前端弹窗用安全 markdown 渲染（先整体转义，只还原粗体/代码/列表）；同一任务只生成一次，重开抽屉重新生成
- 验证：`AiBotTest` 28 个通过（新增 summarizeTask 用例）；真实模型在「test-录屏」任务上生成完整解读
  （1 台设备、耗时 2 分 20 秒、成功、关键过程与注意事项）

## 「AI 解读」点不动 / 弹窗不显示（2026-12-15）
- 现象：任务详情标题旁的「AI 解读」点击无反应。
- 两个原因：
  1. 按钮在窗口顶部约 48px 的拖动区（`-webkit-app-region: drag`）内，Electron 把鼠标按下当成拖动窗口，
     页面收不到 click（JS `.click()` 能触发，真实鼠标不行）。修复：`layout-unified.css` 给
     `html[data-shell='darwin']` 下的 `.el-overlay/.el-drawer/.el-dialog/.el-popper` 显式 `no-drag`。
  2. `<el-dialog>` 默认渲染在抽屉内部，浮层尺寸为 0（请求在跑但看不到弹窗）。修复：加 `append-to-body`。
- 验证：用 CDP `Input.dispatchMouseEvent` 真实鼠标事件点击按钮，弹窗出现（720×186，居中），并生成解读内容。
- 布局修复（用户截图：内容挤成一条窄列）：AI 解读弹窗的容器类名 `.tdd-summary` 与抽屉顶部统计卡片的 grid 样式同名，
  导致内容宽度只有 129px；改名为 `.tdd-ai-summary*`，宽度恢复 688px。
  顺带给 markdown 渲染加了 `#/##/###` 标题支持（结论/关键产出/建议显示为小标题），机器人对话同样生效。

## 盒子「扫描录入」：输入网段自动发现 AIBOX（2026-12-15）
- 需求：设备录入 · 盒子页输入 IP 段，自动识别网段里的盒子并批量录入。
- 实现：`POST /lite/devices/box/scan`（仅回环 + 登录）：CIDR 校验（只允许私网、/23~/32、最多 512 个地址）→
  并发 TCP 探测 11223 → 对端口开着的调只读接口 `POST /containers {"opType":"info","status":"all"}`
  确认是 AIBOX 并取设备数（绝不创建/启动容器）→ 按 address 标记「已录入」。
  前端盒子页新增「扫描录入」弹窗：扫描、勾选、逐行改名、统一填节点账号/机房/管理员，确认后复用 `/mcc/api/arm/update` 逐台创建，
  创建后由现有 Spring 事件链路（ARM_TOPIC_ADD → 节点 → NODE_TOPIC_ADD → 设备）自动同步节点与设备。
- 范围：本期只识别 AIBOX_L02；ARM_3588 / C_ARM_392000 / ARM_3399 需要 BMC/SSH 或网段规则，后续再做。
- P1（同日）：扫描支持 BMC 盒子——除 AIBOX（11223）外，再探测 BMC 端口（默认 80，可改）：
  `GET /bmc/board/list` 返回 code=0 → C_ARM_392000（带 `mobile.c_arm_392000.bmc_cookie`）；
  `GET /cgi-bin/bmcc.cgi?getnodes` 返回 JSON/数组 → ARM_3588。均只读。
  前端：AIBOX/BMC 端口可调、扫描结果可导出 CSV、导入后显示逐台结果（成功/失败）。
  验证：本地假 BMC（18080）分别模拟 392000 与 3588，接口都能正确识别类型与数量。
- 按用户要求（2026-12-15）扫描只保留 AIBOX：去掉 BMC（392000/3588）探测与 BMC 端口输入；导出 CSV、导入逐台结果保留。

## Windows 版启动时多一个黑色命令行窗口（2026-12-16）
- 现象：Windows 安装后打开应用，多出一个标题是 `…\resources\backend\runtime\bin\java.exe` 的黑色命令窗口；
  关掉它等于杀掉内置后端，界面就白屏。
- 原因：Electron 主进程是 GUI 程序、自己没有控制台，`child_process.spawn` 启动控制台程序（内置 JRE 的 java.exe）
  时 Windows 会给它新建一个控制台窗口。
- 修复：`desktop/main.js` 新增 `HIDE_CONSOLE = { windowsHide: true }`，启动内置后端和停止后端用的 `taskkill` 都带上。
  Windows 上 Node 用 `CREATE_NO_WINDOW` 启动：窗口不显示，进程仍持有隐藏的控制台，后端再拉起的
  redis-server / adb / python 子进程继承这个隐藏控制台，也不会各自弹黑框。macOS 该选项被忽略，行为不变。
- 待验证：本次开发机是 macOS，无法实机验证；Windows 包（1.0.65 起）装完应只看到应用窗口，没有命令窗口。

## 企业账号登录不了 / 「用浏览器登录」回不到应用（2026-12-16）
- **企业账号登录不了，根因在平台侧**：直接访问企业域的授权地址（`realms/business`，client `callfans-lite-business`）
  返回 HTTP 400，页面写「客户端已禁用」（英文 `Client is disabled`）；把 client_id 换成 `callfans-lite-biz` /
  `fast-sso-business` / `callfans-business` 都返回「客户端未找到」，说明客户端存在、只是被禁用了。
  而个人域的 `callfans-lite-desktop` 正常返回登录表单（HTTP 200）。→ 需要平台管理员在 OneCloud 里启用
  `callfans-lite-business`（并确认回调白名单 `http://127.0.0.1:13200–13209/auth/cloud/callback`）。
- 应用内表现原来只有一句「平台登录页暂时无法使用，请改用「浏览器登录」」，误导。现在 `LiteCloudAuthController`
  解析平台错误页（`ssoErrorText`）：「客户端已禁用 / Client is disabled」「客户端未找到 / Client not found」
  「无效的参数 / Invalid parameter（redirect_uri）」都翻成具体原因和该找谁；`/start` 生成地址后会先探一次，
  探到错误页直接返回 409 + 原因，不再把人送到一张死页。
- **「用浏览器登录」回不到应用**：桌面外壳的 `will-navigate` 会把非本机地址的跳转交给系统浏览器，
  回调 `http://127.0.0.1:<端口>/auth/cloud/callback` 落在浏览器里，应用窗口根本收不到（原来注释里
  「当前窗口跳到平台登录页」的前提不成立）。现在：`/start?mode=browser` 记录的授权请求，回调时不再 302，
  而是写一张「登录成功/失败，请回到 CallFans Lite」的提示页（票据不进地址栏），票据/错误留给
  `GET /auth/cloud/pending`；前端点「用浏览器登录」后每 1.5 秒轮询领取，拿到票据就换本机会话并完成登录，
  页面显示「已在浏览器打开平台登录页…」和取消按钮。mode=app（缺省）保持原来的 302 行为。
- 验证：单测 `LiteCloudAuthSsoErrorTest` 5 个通过；本机新 jar 上 `/start?realm=business` 返回
  409「平台上的「callfans-lite-business」客户端已被禁用…」，应用内密码登录同样返回该文案；
  无头 Chrome 打开 `/#/login` → 点「用浏览器登录」→ 页面进入等待态并每 1.5s 轮询 → 伪造回调后
  应用内弹出「平台拒绝了登录请求，请重新登录」。（真机企业账号登录要等平台启用客户端后才能验证。）
- 另：本机已绑定一个平台账号时，登录页的「个人/企业」会被锁成绑定类型（单机单账号的设计），
  想换类型需要清掉 `cloud_identity` 绑定，目前没有自助解绑入口。

## 平台账号可以自由切换（2026-12-16，按用户要求去掉单机单账号绑定）
- 需求：不必和本机绑定，个人账号、企业账号都能登录，随时切换。
- 后端：`LiteCloudAuthController` 重写登录落地——`fetchPerms` 先把新账号的菜单权限算出来（企业读 `/access/me`，
  个人读 `/app/me` 的角色/应用准入），算不出来就拒绝登录；`writeIdentity` 再把 sub/realm/账号名/菜单快照
  **一次写完**（原来是 `mapUser` + `syncMenuPermissions` 两步、且换账号直接拒绝）。所以：
  - 换账号 = 同一行 `cloud_identity` 改绑（`local_user_id` 仍是 1，设备/任务等本机数据不跟着账号走）；
  - 菜单权限整行换成新账号的，旧的不会残留；企业账号这次读不到权限时，只有「同一个账号」才沿用上次快照；
  - 失败时不会留下半截状态（新账号权限读不到 → 登录被拒，绑定不动）。
- 前端登录页：去掉「本机已绑定 → 锁定账号类型」的逻辑，个人/企业随时可切；本机上次用的类型只在没有
  「记住账号」时用来预填，并显示一行「上次登录：xx（个人/企业），可直接用其他账号登录切换」。
- 验证：`LiteCloudIdentitySwitchTest` 3 个通过（首次绑定、换账号整行替换不残留旧菜单、同账号沿用快照、切回个人账号按角色重算）。

## 自动更新下载超时（2026-12-16）
- 现象：「高性能设置 → 应用更新」点下载，等一会儿报 `下载失败：timeout`（当前 1.0.63 → 1.0.64，mac dmg 340MB）。
- 原因：直连 GitHub Release 实测 10KB/s 左右、还会卡死；原实现只连直连、30 秒没有新数据就断，且失败就删除临时文件，无法续传。
- 修复：新增 `desktop/updater-download.js`——「直连 + 镜像前缀（ghfast.top / gh-proxy.com，可在
  `~/.callfans/config/update.json` 的 `downloadMirrors` 覆盖）」多地址尝试，`.part` 断点续传（Range/206），
  超时放宽到 60 秒无数据，下完再用 GitHub 上的 `SHA256SUMS.txt` 校验；`desktop/updater.js` 改用它。
- 验证：`desktop` 单测 24 个通过（新增 4 个：断线续传、镜像兜底、哈希不符丢弃、Content-Range 解析）；
  真实网络冒烟：SHA256SUMS.txt 直连成功；dmg 走 ghfast 镜像 Range 2MB 约 195KB/s（直连仅 10KB/s）。
- 注意：修的是外壳代码，用户要装过一次含此修复的包（1.0.65 起）之后，后续更新才会自动走镜像+续传；
  从 1.0.63/1.0.64 升上来这一次仍需要手动下载安装（可用镜像地址）。
- 追加（同日，用户反馈"本地开了代理仍然超时"）：Node 的 `https.get` 不读 macOS 系统代理，浏览器走代理很快、应用却直连。
  实测同机：直连 ~10KB/s；Electron `net`（Chromium 网络栈，自动用系统代理）拉 4MB 只要 0.4–0.5 秒（4–10MB/s）。
  现在 `updater-download.js` 在 Electron 里用 `net`：安装包优先走代理（失败再直连/镜像），更新源与 SHA256SUMS 直连优先
  （共用代理出口 IP 容易触发 GitHub API 403），单测仍走 node http。

## 桌面壳迁移到 Tauri（2026-12-16 起，按用户要求「之后都用这个框架打包」）
- 决定：新工程 `desktop-tauri/`（Tauri v2 + Rust），Electron 版（desktop/）在功能对齐前继续用于发版。
- 已完成第一里程碑：数据目录解析（~/.callfans，旧 ~/CallFans 迁移）、端口挑选、内置后端启动
  （JRE + jar + Redis，参数与 Electron 版一致）、就绪探测、闪屏 → 跳转应用、单实例、托盘、菜单、
  关窗即隐藏、退出停后端；`shim.js` 注入 `window.callfansDesktop.platform` 与顶栏拖动（WKWebView 不认
  `-webkit-app-region`），并先把 `restart_backend` 命令接上。实测：`cargo run` 起窗口 → 显示登录页。
- 待办：① 应用更新（把 updater.js/updater-download.js 的「镜像 + 续传 + 系统代理 + SHA256 + 空闲门」搬到 Rust）；
  ② 高性能设置的重启回滚（runtime.json/通知 config-rolled-back、port-changed）；③ 打包脚本与 CI
  （resources/backend 组装、tauri build、产物改名与现有自动更新命名一致、内置 node 供直播流服务）；
  ④ 前端壳相关细节（红绿灯位置、菜单中文化核对、麦克风权限 Info.plist）。
- 环境：本机已装 Rust（rsproxy 镜像），`desktop-tauri` 里 `cargo check` / `cargo run` 可过。

## 企业版多用户与数据共享（2026-12-16，设计与计划）
- 设计文档：`docs/企业版-用户与数据共享方案.md`（企业用户目录、账号/代理/设备分配、成员登录只看自己的数据、
  团队共享/主机模式、权限模型、数据表、接口、安全、分阶段计划与验收标准）。
- 关键结论：Lite 是单机应用、本机库不能互通；跨机器共享只有三条路——企业中心化（平台存）、主机模式（本地主机对外服务）、
  单机多用户（每台一份）。推荐先做「单机多用户」（与平台无关、3–5 天），并行做「团队共享」，中心化等平台提供 API。
- 可复用：上游已是多用户模型（sys_user、social_user_account、social_user_network、设备授权），
  且已有 31 处按登录用户收窄的查询；局域网通道（LiteLanShareService）可作团队主机服务的基础。

## 企业版 P0：本机多用户（2026-12-17）
- 迁移 V31：`cloud_identity.member_role`（owner/admin/member）；从导入的 `social_user_account` / `social_user_network`
  回填 `sys_user`（本机从 1 个用户补到 23 个，分配关系里的 user_id 都有对应的人了）。
- 登录映射（`LiteCloudAuthController.writeIdentity`）：
  - 本机第一次绑定 → 接管 user_id=1（主机用户，看全量）；
  - 个人账号一台机器只有一个，换账号改绑 user 1；
  - 企业账号按 用户名/邮箱/手机号 匹配本机用户（忽略大小写、不匹配 user 1），匹配到就复用它的分配关系；
    匹配不到新建成员；本机还没有企业管理员时，第一个企业账号接管管理员（bootstrap，后续可由 owner 调整，UI 待做）。
  - 同一个平台账号重复登录始终回到同一个本机用户，各自的菜单权限快照互不覆盖。
- 管理员名单：`LiteAdminRegistry`（commons）+ `SecurityUtils.isAdmin` 钩子；`LiteRoleRegistry` 启动/登录后把
  `member_role IN (owner, admin)` 刷进名单——上游 31 处「按用户收窄」的判断里，企业管理员等同 user_id=1 看全量。
- 验证：单测 7 个（首次绑定、企业管理员 bootstrap、后续账号是成员、按名匹配、重复登录、个人换绑、成员非管理员且管理员生效）；
  后端 `mvn test` 全绿（StorageSyncEngineTest 为已知偶发，单独跑通过）。本机已装新 jar，日志「本机管理员名单：[1]」。
- 待办：企业管理员/成员的 UI（用户管理页展示角色、切换）、成员登录后的菜单与数据范围回归、P1 平台目录对账。

## 企业版：用户/分配数据以 OneCloud 平台为准（2026-12-17）
- 需求：分配页（社媒账号 / 代理管理 / 容器资源管理）的用户目录与分配关系都从 OneCloud 平台查，不再用本机
  `sys_user`；分配只对企业账号开放，个人账号不显示也不可用。
- 实现：
  - `LiteCloudTokens`：企业登录后保存 access（内存）+ refresh（`~/.callfans/config/cloud-token.json`，0600），
    过期自动 refresh；切回个人账号时清空并删文件。
  - `PlatformProxyService` + `PlatformProxyInterceptor`：当前身份是企业账号时，把 `/platform/accounts/**`、
    `/platform/allocation/**` 原样反代到 `{callfans.lite.cloud.business.platform-base}`（默认
    `https://console.callfansai.com`，可用同名的环境变量覆盖），带 Bearer 令牌；平台 401 时返回「平台登录已过期」。
  - 个人账号：用户目录/分配/按用户查等接口 403「分配功能仅企业账号可用」，其余（账号分页等）仍走本机。
  - `/auth/getInfo` 增加 `realm`；前端 `AllocationPanel` 非企业账号显示空状态，不再露出分配 UI。
- 实测：`console.callfansai.com` 上试过的四种前缀（/api/v1/platform、/api/v1、/api/platform、/platform）分别 404/404/404/405，
  说明 OneCloud 控制台没有暴露这些数据接口（/platform 是前端 SPA）。目前策略：平台优先，全部不通就落回本机实现并记 WARN
  （页面不会挂）；拿到平台真实接口地址后改 `callfans.lite.cloud.business.api-base`/候选前缀即可切过去。
- 重启后企业身份：`LiteCloudTokens` 启动时读 refresh token 文件恢复成 business（不用重新登录）。

## 企业账号登录后「操作异常请联系管理员」（2026-12-17）
- 现象：企业管理员登录后页面报「操作异常请联系管理员」，日志是 `NullPointerException ... SysUser.getRoles() is null`
  与 `/platform/asset/account/page 权限校验失败`。
- 原因：新建的本机企业用户没有 `sys_user_role` 行——上游 `DataScopeAspect` 会遍历 `user.getRoles()` 直接 NPE；
  `SysPermissionService` 又只把 `*:*:*` 给 `user_id=1`，所以企业管理员调带 `@PreAuthorize` 的接口 403。
- 修复：V32 给所有本机用户补「超级管理员」角色行（Lite 本机 RBAC 只用来兜历史代码，菜单由 OneCloud 决定）；
  `DataScopeAspect` 对空角色做保护；登录新建用户时同时写角色行；`SysPermissionService` / `LoginUser.isAdmin()`
  把 `LiteAdminRegistry`（owner/admin）与 user_id=1 同等看待（普通成员仍按 social_user_account 收窄数据）。
- 验证：本机 24 用户 24 角色行；后端测试全绿。

## 企业版：分配弹窗的用户目录改接 OneCloud（2026-12-17）
- 从 staff 控制台抓包确认平台用户目录接口：`GET https://console.callfansai.com/api/v1/access/users`（Bearer，返回数组：
  id/name/initials/email），同一套 API 还有 `/access/me`、`/access/permissions`。
- 实测：**企业账号（business realm）的令牌调 `/access/users` 得到 403（空响应体）**；其他候选 `/tenant/users`、`/users`、
  `/members`、`/tenant/members`、`/org/users` 均 404——说明该接口是平台员工（staff）权限，租户账号用不了。
- Lite 侧已落地：`LitePlatformUsers` 按候选路径探测并记录状态码；拿到平台用户后按 邮箱/用户名 映射成本机用户
  （`lite_platform_user` 表，V33），分配弹窗右侧展示本地 user_id，现有本地分配逻辑不变；平台不可用时落回本机用户并 WARN。
- 需要平台侧二选一：给企业租户开放 `/access/users`（按租户收窄），或提供租户维度的用户目录接口。
- 追加（2026-12-17）：按用户要求**删除本机回填的企业用户**（V34，只保留 user_id=1 与真正登录过的平台账号），
  分配弹窗的用户目录改为**只查平台**、拿不到就返回空列表（不再退回本机用户表）。
  用企业账号令牌继续探测：`/access/users` 403、`/access/roles` 403、`/access/apps` 405、`/access/groups` 400，
  `/me` 字段只有 [id,name,initials,email,username,realm,status,mfa,role,groups,apps]（没有租户 id）——
  平台目前没有向租户开放"本企业用户目录"接口，需要平台侧开放或新增（如 `GET /api/v1/tenant/users`）。
- 追加（2026-12-17，用户从 tenant 控制台抓包）：**企业员工目录接口是 `GET /api/v1/workspace/users`**，返回
  `[{id:"u-…", tenantId:"humility", username:"m-…", name:"…", status:…}]`，**企业账号（business 域）令牌可用（200）**。
  Lite 的候选路径已把它放第一位；实测拉到 9 个本企业用户并按 id 映射成本机用户（128–136），分配弹窗右侧正常展示。
  （`/access/users` 是平台员工权限，仍 403，不再使用。）

## AI：企业账号免配置直接用平台模型（方案 A，客户端就绪；2026-12-17）
- 实测：企业令牌直接调 `https://api.callfansai.com/v1/chat/completions` → 401，LiteLLM 只认 `sk-` 虚拟 key，
  `enable_jwt_auth` 未开启；`/api/v1/workspace/me` 有 7 个 key 但只返回元数据（id/alias/keyId/status），取不到明文。
- 用户选定方案 A（网关开 JWT 认证）。Lite 侧已实现：没有本地模型配置且当前是企业账号时，
  `AiAgentService.activeModel()` 回退到「平台模型（自动）」——模型名取自 `/api/v1/workspace/me/models`（优先 deepseek），
  `baseUrl=https://api.callfansai.com/v1`，每次请求前用 `LiteCloudTokens` 现取 access token 当 key（自动续期）。
  网关返回的 `LiteLLM Virtual Key expected` 会翻成「平台 AI 网关还没有开启 JWT 认证…」。
- 单测：`AiPlatformModelTest` 3 个（无配置回退、本地配置优先、两边都没有仍提示配置）。
- 生效条件：平台在 LiteLLM 打开 `general_settings.enable_jwt_auth: true` 并把 JWT 用户映射到可用模型。
- 追加：**个人账号同样适用**——`LiteCloudTokens` 按登录门户保存令牌（consumer 用 `callfans-lite-desktop`、business 用
  `callfans-lite-business`，刷新时用各自 issuer/client），`LitePlatformAi.available()` 改为「有平台令牌即可」。
  本地没有 AI 配置时，个人账号也会走「平台模型（自动）」。待验证：consumer 令牌能否访问 `/api/v1/workspace/me/models`
  （workspace 可能是租户概念）；不行的话需要平台给个人账号开放模型目录或同样开 JWT。

## Tauri 打包（2026-12-17）：macOS 脚本跑通
- 新增 `scripts/package-desktop-tauri-mac.sh`：组装 `desktop-tauri/src-tauri/resources/backend`（jlink JRE、jar、redis、
  streaming-server、node）→ `tauri build --bundles app,dmg` → 产物为 `dist/CallFans-Lite-<ver>-mac-<arch>.dmg` + `dist/CallFans Lite.app`。
- 修了两处问题：① Rust 主进程的 backend_dir 原先写死相对路径，打包后要按 `resource_dir()/backend` 解析（开发时回落到
  `resources/backend`）；② 重复构建时 tauri-build 覆盖 `target/release/backend` 里 jlink 的只读/符号链接文件会报
  Permission denied，脚本构建前先清掉它。③ 打完 dmg 后 tauri 会清掉 bundle/macos 的 .app，脚本会再补一次 app-only 构建。
- 实测：dmg 326MB（Electron 版 386MB），装到 /Applications 后启动正常、后端 21 秒就绪、界面正常。
- 待办：Tauri 的 CI 打包任务（mac + win）、自动更新搬到 Rust、高性能设置重启回滚。

## 团队共享（主机模式，不区分个人 / 企业账号）（2026-12-17）
- 需求：任何账号（个人 / 企业）都能把自己的数据「邀请」给别人共享，类似团队——主机建团队、发一次性邀请串；
  被邀请人在自己电脑的 Lite 里粘贴邀请串，经局域网连到主机，看到 / 操作主机的数据。
- 架构（跨电脑、仅局域网，复用 `LiteLanShareService` 的思路）：
  - 主机：额外 Tomcat 连接器（HTTPS 自签证书 `team-tls.p12`，默认端口 13202，只放行 `/team/**`）+ 团队数据表（V35）：
    `lite_team`（名称 / 默认权限）、`lite_team_invite`（邀请码只存 SHA-256，24h 有效、一次性）、
    `lite_team_member`（成员令牌只存 SHA-256，可吊销，权限 `operate` / `view`）。
  - 邀请串 `CFT1.<base64url(JSON)>` = 团队名 + 邀请码 + 主机局域网地址（https）+ 主机证书 DER 的 SHA-256 指纹；
    成员端连主机时校验证书指纹（防中间人）。
  - 成员端：`lite_team_host` 保存加入的主机（当前启用的一台按本机用户区分）；`LiteTeamProxyFilter` 在启用主机后把
    业务数据接口（`/social/**`、`/platform/**`、`/mcc/**`、`/cloud/**`、`/oss/**`、`/lite/storage/**`、`/rpa-local/**`，
    团队管理 `/social/team/**` 与登录 `/auth/**`、本机设置 `/lite/**` 除外）带上成员令牌转发到主机 `/team/api/**`。
  - 主机 `/team/api/**`：校验成员令牌与权限（`view` 只能 GET/HEAD/OPTIONS），按白名单放行（不开放主机的本机设置 / 团队管理），
    然后用主机用户（team.owner_user_id）的本机会话令牌回环调用自己的业务接口，响应按流返回（SSE 也可用）。
    成员端不落库，写操作统一由主机落库并归属主机用户。
  - 页面：新增「团队共享」菜单（菜单 3075，app 4，所有登录用户可见，不依赖 OneCloud 授权）→ `views/TeamShare/index.vue`：
    主机侧建团队 / 选默认权限 / 生成邀请串（只显示一次）/ 成员列表与移除 / 停止共享；
    成员侧粘贴邀请串加入 / 查看在线状态 / 切换到此主机 / 返回本机数据（切换后自动刷新页面）。
  - `/auth/getInfo` 增加 `hostMode`（当前是否在看主机数据、团队名与权限）。
  - 已知限制：WebSocket 类实时通道（设备投屏等）暂不能跨电脑转发。
- 单测：`LiteTeamTest`（邀请串编解码、访问规则、邀请一次性 / 过期 / 吊销、权限变更、成员端启用停用）、
  `LiteTeamApiTest`（MockMvc + JDK HttpServer：转发以主机用户身份、只读禁写、本机接口不开放、无效邀请码）。

## 运行环境：Python 脚本环境一键安装（2026-12-17）
- 需求：运行环境里的 Python 脚本环境也加「下载安装」；下载慢可以切换国内镜像。
- 实现（`PythonRuntimeInstaller` + `LiteEnvService` + `LiteScriptRunner`）：
  - 下载 python-build-standalone CPython 3.12.16（release 20261215）`install_only_stripped` 免安装包，版本与 sha256 写死；
    解压到 `~/.callfans/runtime/python`（自写 tar.gz 解压：普通文件 / 目录 / 符号链接，防路径穿越）；
  - 用它创建虚拟环境 `~/.callfans/runtime/py`（先建到临时目录再原子搬过去，失败清理），再用 pip 安装 `sma-autoui==1.3.0`
    及依赖到该虚拟环境；`LiteScriptRunner` 改为运行中动态选择 `runtime/py` 里的 python（安装完立即生效，Windows 认 `Scripts/python.exe`）；
  - 下载源：`auto`（默认，国内镜像优先）/ `mirror`（npmmirror 的 python-build-standalone + 清华 / 阿里 PyPI 镜像）/
    `official`（GitHub Release + PyPI 官方）；选定的源失败自动换另一个；下载带进度日志、sha256 校验、读超时 60 秒，拒绝非 HTTPS（本机回环测试除外）；
  - 接口：`POST /lite/env/install/python?source=mirror|official`，`/check` 的 python 项 `canInstall=true`；
  - 前端 `EnvCheckPanel`：python 行显示「下载源：国内镜像 / 官方源」切换（默认国内镜像），下方「下载安装」。
- 测试：`PythonRuntimeInstallerTest`（5）、`LiteEnvServiceTest`（3）、`EnvCheck.test.ts`（3）全过。
- 未验证：本机访问 npmmirror CDN / GitHub Release 很慢，没跑真实完整下载 + pip 安装；PyPI 只有 1.3.0（开发机装的 1.3.2 来自源码）。

## 团队共享：成员把主机资源拉到本机（分配到本机）（2026-12-17）
- 需求：成员连上主机共享数据后，勾选主机的社媒账号 / 代理 / 设备，「拉到本机」→ 复制进自己电脑 Lite 的本地库并归属当前本机用户；
  返回本机数据后可在本机继续查看 / 使用（不再依赖主机在线）。
- 实现：
  - 迁移 V36：`lite_team_pulled(host_url, type, host_id, local_id, pulled_at)` 唯一索引去重（同一主机同一资源重复拉取跳过）；
  - 主机侧 `/team/pull/list`（按类型分页 + 关键字，返回 id/name/detail）与 `/team/export`（按 id 导出完整行；
    设备额外带出引用的 `mobile_arm_server` / `mobile_arm_node` 行），成员令牌鉴权；
  - 成员侧 `/social/team/host/pull/list`、`/social/team/host/pull`（`LiteTeamPullController` + `LiteTeamPullService`）：
    走当前启用主机导出 → 按本机表结构复制行（新自增 id，creator/updator 记本机用户）→ 绑定本机用户
    （账号 `social_user_account`、代理 `social_user_network`、设备 `mobile_device_org`）；
    账号复制时清掉主机设备绑定与登录态（`device_*` 置 `-`/空，`login_status=NOT_LOGIN`）；设备把 `arm_id`/`node_id`
    映射到本机已有的同地址 ARM 服务器/节点，本机没有就补一份；
  - 前端 TeamShare 页：启用中的主机行加「拉取资源到本机」按钮 → 弹窗按「社媒账号 / 代理 / 设备」页签搜索勾选 →
    确认后调用拉取，显示新增 / 已存在 / 失败数量。
- 测试：`LiteTeamPullTest`(5)（主机列表/导出、账号/代理/设备复制与绑定、ARM 引用重映射、去重、类型校验）、
  `LiteTeamApiTest` 增加 `/team/pull/list`、`/team/export` 鉴权/参数校验用例；`SqliteDataSourceConfigTest` 表数 151→152。
- 已知限制：拉取是复制不是转移（主机数据不变）；设备是否可用取决于成员本机能连到设备 IP；账号需在本机重新绑设备登录；
  主机的账号分组 / 设备-代理关联 / 计划等关系表不随资源一起复制。

## 多机集群共享（2026-12-18，按用户确认的 4 项决策实施）
- 需求/决策：每个 Lite 是一个节点，互为主从；局域网发现 + 一次性节点邀请串（`CFC1.`）；数据面保持「全量数据互代理到选定主节点」；
  设备投屏区分 USB 中继与 WiFi（`ip:port`）adb 直连（失败自动回退中继）；跨节点找设备走「本机缓存直连 → 递归查链（visited/4 跳/2s/8s）→
  命中后双向注册并缓存直连路由」；任务统一交给设备归属节点执行；节点心跳 5s / 2s / 连续 3 次判离线，设备上下线事件互相告知并落离线记录。
  完整方案见 `TODO_system-architect.md`。
- 迁移 V37：`lite_cluster_node / invite / peer / route / job / event / device_ref / bind_ticket` 8 张表（表数 152→160）。
- 后端（`admin/.../lite/cluster/`）：
  - `LiteClusterIdentity`（节点身份）、`LiteClusterCodec`（`CFC1.` 邀请串）、`LiteClusterDiscovery`（UDP 13203 广播发现，仅展示）；
  - `LiteClusterPeerService`：一次性邀请码、握手时双向交换令牌（`token_out` 明文只在本机库、`token_in_hash` 校验），固定证书指纹 HTTPS 客户端；
  - `LiteClusterRouteService`：路由缓存 + 递归查链 + 一次性绑定票据 + `/team/cluster/bind` 双向注册 + exists 校验/滑动续期；
  - `LiteClusterEventService` + `LiteClusterHeartbeatJob`：心跳状态机、设备上下线事件幂等传播（TTL 2 跳）、节点离线派生设备离线、离线记录配对/清理/分页查询；
  - 设备面：`ClusterDeviceRouter` + `ClusterDeviceProxyFilter` 把远端设备（`lite_cluster_device_ref` 或拉取到本机的设备副本）的
    截图/输入/剪贴板/工具/文件/stream-ticket 代理到归属节点 `/team/cluster/api/device/{key}/**`；WiFi 设备投屏/控制类接口先试
    `ClusterAdbDirect`（TCP 预检 + 默认 adb server `adb connect`，20s 成功缓存 / 15s 失败冷却），成功本机直连，失败回退中继；
  - 实时投屏：`ClusterTicketRegistry` + `ClusterWsBridge` + `LiteClusterWsHandler`（`/team/cluster/ws/device/{key}`、`/team/cluster/ws/device-id/{id}`）
    由本机后端发起固定指纹 WSS 桥接（浏览器帧原样透传），归属节点用代理 `WebSocketSession` 复用现有 `LiteStreamService` 的 scrcpy 会话/慢观看者/5s 空闲关闭；
    同时补上团队主机模式的 WS 投屏（`LiteTeamProxyFilter` 记录主节点票据并改写 path，`LiteTeamRules` 排除 `/social/cluster/**`）；
  - 任务面：`ClusterJobRouter` + `LiteClusterRpaController`：`/rpa-local/jobs/run` 的 `phones_run` 归属同一远端节点时转发到
    `/team/cluster/rpa/jobs/run`（幂等键 `X-Cluster-Job-Key`），记 `lite_cluster_job(job_id→owner)`，后续状态/详情/按名查询/链接/停止/日志按映射转发；
    多节点或本机+远端混合任务直接返回失败提示（MVP 限制）；
  - 设备状态：`LiteAdbDeviceService` 暴露 `ownedSerials()` 并接入集群设备上下线事件钩子；`LiteDeviceScreenService.serialOf` 支持 WiFi 直连的集群虚拟引用。
- 前端：新增菜单 3076「集群共享」（`views/ClusterShare/index.vue`、`api/core/cluster.ts`、`locales/{zh-CN,en-US}/cluster.json`）：
  本机节点/改名/集群开关、节点邀请与加入、局域网发现列表、节点列表（在线/延迟/权限/移除）、共享设备（投屏打开 `LiteScreen`）、路由表（重新校验）、
  离线记录分页筛选；8s 轮询刷新在线状态。
- 测试：新增 13 个用例（`LiteClusterPeerTest` 3、`LiteClusterRouteTest` 2（d→c→b→a 查链/双向注册/缓存命中/防环/票据一次性）、
  `LiteClusterHeartbeatEventTest` 2、`ClusterDeviceRouterTest` 2、`ClusterJobRouterTest` 2、`LiteClusterApiTest` 2）；
  回归 `LiteTeam*Test`、`SqliteDataSourceConfigTest`、`LiteAdbDeviceServiceTest`、`LiteDeviceScreenServiceTest`、`LiteScriptRunnerTest`、
  `DynamicAppMenuTest` 等共 72 个用例全过；前端 `vite build --mode lite` 通过。
- 本机实测：打包 jar 安装到 `/Applications/CallFans Lite.app` 启动成功，V37 迁移执行（结构版本 37），集群 UDP 13203 已监听，
  `/team/cluster/heartbeat` 无令牌返回 401。真机双机联调（USB 中继/WiFi 直连/跨节点任务）尚未做，实时 WS 桥接未做双机端到端验证；
  跨节点任务录屏查看/多设备跨节点 job/云机跨节点暂未纳入。

## 多机集群共享：评审后调整（2026-12-18，/grill-me 共识冻结）
- 规模拓扑：按 20–50 节点、互通内网/VPN 调整；UDP 广播只做同网段发现，跨网段用邀请串/手工地址。
- 权限：保持现状——本机任意登录用户可管理集群，节点邀请固定 `operate`；每个节点独立控制入站权限。
- 设备共享与 busy：迁移 V38 新增 `lite_cluster_device_share`；设备默认共享、可按设备关闭（`POST /social/cluster/devices/{key}/share`），
  关闭后立即从快照/查链/新任务/新投屏移除并推送 `DEVICE_UNSHARED`，对端删引用/路由并断开远端投屏（已运行任务不杀）；
  快照/`exists` 返回 `busy`（运行/排队任务、实时投屏或剪贴板会话活跃），WiFi 直连只在 `wifi && !busy` 时尝试，否则回退归属节点中继。
- 查链：改为并行向按延迟排序的前 min(邻居数, 4) 个未访问邻居 fan-out；`queryId` 2 秒去重；3 跳、单跳 2s、整体 6s、失败负缓存 5s；
  直连路由命中直接返回（exists 校验缓存改为 5s，路由滑动续期）。
- 心跳与事件：心跳 10s 间隔 / 3s 超时 / 连续 3 次失败判离线 / 1 次成功恢复，线程池并发 8、单轮总超时 15s；事件只向直连对端推送，
  不再多跳传播，其余靠心跳摘要变化拉 `/team/cluster/devices` 快照对齐（快照缺失设备自动清引用/路由/投屏）。
- 多设备跨节点 job：D 生成逻辑父 job_id（UUID），按归属节点拆子 job（含本机子 job）并行下发；`lite_cluster_job` 增加 `parent_job_id`；
  tasks/state/by-name/link/stop 聚合（状态优先级 Running > Waiting > Failed > Timeout > Canceled > Successful）；
  任一归属节点失败则原子回滚已启动子 job 并保留已启动子 job 映射；日志按子 job 前缀路由。
- 跨节点任务录屏：归属节点新增 `/team/cluster/rpa/recordings`（按 rpaTaskId 元数据）与 `/team/cluster/rpa/recording-file`（Range 流）；
  发起节点 `/lite/task-recordings` 合并本地+远端列表，`/lite/storage/task-recordings/**` 本机无文件时用本机签名校验后流式代理归属节点（不落盘）。
- B 路径提示：远端设备聚合项带 `remoteTaskHint`，集群页新增数据归属提示；转发任务到归属节点时任务日志首行写入
  「集群任务由节点 D 发起，在设备归属节点执行，脚本内勿依赖本节点账号/任务数据回调」。
- 审计：新增 `lite_cluster_audit`（节点/动作/对象/结果/时间，保留 30 天或 5000 条）；记录对端设备写操作、任务 run/stop、绑定/退出/权限/移除/设备共享开关；
  API `GET /social/cluster/audit`，集群页新增操作审计表。
- 测试：集群用例 17 个全过（新增多节点拆分聚合、原子回滚、queryId 去重/负缓存/停止共享、UNSHARED 事件、busy 判定、录屏聚合代理相关分组）；
  回归 76 个用例全过；前端 vite build 通过；打包安装本机运行成功，V38 迁移执行（结构版本 38）。
- 仍未做：双机真机端到端联调（2 台同局域网电脑 + USB/WiFi 真机 + Windows 节点 + WiFi 不可达回退场景）待用户环境实测；
  云机/ARM/盒子跨节点单列不在本期。

## 多机集群共享：加固与运维增强（2026-12-30，1.0.123–1.0.128）
- 修复：19 位雪花 ID 的 ARM 共享 key 解析；US/Android 任务 `is_real_phone` `"1"`/`"true"` 口径统一；
  任务地址 `ip:5555`/设备 id 到共享引用 `arm-key` 的规范化；旧失败任务遗留 `IN_EXECUTION` 子日志/Redis 占位导致的后续任务误判忙；
  归属节点上下文缺失时自动补齐 `accountId`；脚本截图/文档/JSON 上传代理回发起节点；任务完成回调与扫描终态兜底。
- 设备共享增强：V50 共享有效期 + 节点版本/最近同步时间；V51 对端节点设备范围 ACL、单设备只读共享；V52 只读标记同步到远端引用；
  批量共享开关、强制断开占用、共享范围筛选、只读 UI 控制禁用；节点健康面板（版本/延迟/最近同步/立即同步/告警）。
- 通知与审计：节点离线/上线、共享设备任务开始、移除节点站内通知；审计 CSV 导出；过期跨节点 job 定时清理。
- 测试/打包：集群/任务相关单测与前端构建通过；本地 Mac 与 Linux deb 1.0.123–1.0.128 已生成（手工替换本地应用/重打包 deb，未提交/未打 tag）。
- 仍待办：双机/多机真机端到端与故障注入自动化、性能压测、完整 origin 业务数据回调代理、部署文档（已补 docs/多机集群共享.md）、CI 发版验证。
