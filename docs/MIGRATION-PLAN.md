# 高性能模式数据迁移方案（待评审）

状态：**方案，未实施**。写于 2026-12-08；同日按你的决策更新（见 §8，已决项）。标注「事实」的来自代码和本机数据库的只读检查；标注「方案」的是建议；标注「未验证」的需要实测。

## 1. 范围与结论

| 项 | 现状 | 迁移什么 | 本方案 |
|---|---|---|---|
| 缓存 内置 Redis → 外部 Redis | 已可切换 | 不迁移（临时数据） | 只补「切换前检查」，见 §6 |
| 定时任务 本机 → XXL-JOB | 已可切换 | 本机动态任务不会带过去 | 补「任务重建」，见 §6 |
| **数据库 SQLite → MySQL** | 按钮禁用 | **需要迁移全部业务数据** | §3，主体 |
| **文件存储 本地目录 → MinIO** | 按钮禁用 | **需要迁移全部文件** | §4 |

核心判断：**数据量很小，迁移本身不难；难点在于「方言兼容」「库拆分」「不能丢数据也不能留半截」。** 所以方案重点是：先做预检和试运行，正式迁移时停写、校验、可回退。

## 2. 事实（本机检查结果）

数据库（`~/CallFans/db/app.sqlite`）：
- 文件 21 MB；**142 张业务表**（含 sys_* 和 Lite 新增表；早先写的 145 把系统内部表也算进去了，已更正）、162 个索引、63 个触发器。
- 最大的表：任务日志 10,940 行、任务 8,341 行、账号同步 8,124 行、任务排期 5,778 行、计划关联 4,464 行。**没有超过 1.1 万行的表，全库估计几十万行以内**，一次导入以分钟计。
- 表来源：135 张由现网三个 MySQL 库（`callfans-standard`、`gy_gateway`、`callfans_rx`）转换而来，合并进一个 SQLite；另有 Lite 新增的表：我从迁移脚本里找到 8 张（`lite_job`、`cloud_identity`、`notify_app_config`、`notify_channel`、`notify_channel_audit`、`notify_log`、`notify_rule`、`platform_top_device`）。145 减 135 是 10，**另外 2 张的来源我没有逐一核对**，实施 P0 时要补清。
- 主键：自增列是 `INTEGER PRIMARY KEY AUTOINCREMENT`，业务雪花 ID 是整数，存取一致。
- 时间列：存的是 `yyyy-MM-dd HH:mm:ss` 文本，不是时间戳。
- 触发器 63 个：全部是把 MySQL 的 `ON UPDATE CURRENT_TIMESTAMP` 翻译过来的。

文件存储（`~/CallFans/storage`）：
- 3 个桶目录：`social-media`（应用图标、素材）、`task-screenshot-bucket`、`task-documents-bucket`；共 38 个文件、约 1.4 MB。
- 数据库里存的是相对路径（如 `social/oss/view/<文件名>`），由 `UploadFile` 按「业务桶 → 截图桶 → 文档桶」顺序查找。

## 3. 数据库：SQLite → MySQL

### 3.1 切换前必须先解决的问题（阻塞项）

**A. 方言不兼容（事实，已查出）**。Lite 里有一批只能在 SQLite 上跑的 SQL：

| 位置 | 写法 | 改法 |
|---|---|---|
| `LiteAdbDeviceService`（9 处）、`NotifyChannelService`（5 处）、`PlatformAssetService`、`LiteTaskReconcileJob` | `datetime('now','localtime')` | 改成由 Java 传入时间参数（两种库都通用），不用库函数 |
| `DataCenterOverviewMapper.xml`（8 处） | `strftime('%s', …)` | 用 MyBatis `databaseId` 分写 MySQL 的 `UNIX_TIMESTAMP(…)` |
| `PlatformAssetService` | `INSERT OR REPLACE` | MySQL 用 `INSERT … ON DUPLICATE KEY UPDATE` / `REPLACE INTO` |
| `NotifyChannelService` | `last_insert_rowid()` | 改用 JDBC 的 `KeyHolder` 取自增 ID |
| `LiteDbOptimize`、`SqliteSchemaMigrator` | `PRAGMA …` | 只在 SQLite 模式下执行，MySQL 模式跳过 |
| `LiteMenuAccess`、`LiteScriptRunner` 等 | 直接用 `JdbcTemplate` | 逐个审一遍，目前没发现更多方言写法，**但没做全量验证** |

另外，`MysqlCompatFunctions` 是在 SQLite 里**模拟** MySQL 函数（`now`、`concat`、`date_format` 等），反过来不会有问题，因为 MySQL 本来就有这些函数。

**B. 目标库的建表脚本（已部分解决）**
- `callfans-standard` 业务表：用仓库已有的 `deploy/mysql/init/01_schema.sql`（84 张表）；缺的列按 `V*.sql` 迁移补成 MySQL 增量脚本。
- **rx（接收方）10 张表：你已提供现网建表脚本**，已存为 `backend/deploy/mysql/init/09_rx_schema.sql`（合库，不带库名前缀）。我逐列对比了本机 SQLite 里的 rx 表，**10 张表的列完全一致**。
- **gy_gateway 不再迁移（你的决策：菜单由 OneCloud 提供）**。但我核实了代码，**不能当它完全不存在**：
  - 本机还保留 `sys_user`、`sys_role`、`sys_dept`、`sys_config` 等 17 张 `sys_*` 表（大多是空的，`sys_user` 1 行、`sys_role` 1 行、`sys_config` 3 行、`sys_logininfor` 19 行）。
  - SQL 里还有 **3 处**用 `gy_gateway.sys_user` 做用户关联（`DeviceOrgMapper.xml`、`MobileDeviceMapper.xml` 两处、`ImportDataTaskCoreServiceImpl`），登录映射也依赖 `sys_user`。所以这些 `sys_*` 表要跟着进 MySQL，**但不需要现网 gy_gateway 的建表脚本**：用 `V1__baseline.sql` 里的定义反向生成 MySQL DDL 即可（只有 17 张、数据极少）。
  - 合库后，这 3 处 SQL 去掉 `gy_gateway.` 前缀；`application.yaml` 里 `primary: gy_gateway` 和 `DB.SSO` 常量改为指向唯一的库。
  - **未验证：** 反向生成的 `sys_*` 类型是否与现网一致。风险很低，因为只用到 `sys_user` 等少数几张。

**C. Lite 独有的 8 张表（已决：全部放进 MySQL，数据一并迁移）**：`lite_job`、`cloud_identity`、`notify_app_config`、`notify_channel`、`notify_channel_audit`、`notify_log`、`notify_rule`、`platform_top_device`。需要补 MySQL 建表脚本，迁移时与业务表同一套流程。

### 3.2 数据转换规则

| 项 | SQLite 里 | 迁移时 |
|---|---|---|
| 时间 | 文本 `yyyy-MM-dd HH:mm:ss` | 原样写入 `DATETIME`（按业务时区，`callfans.timezone`） |
| 自增主键 | `AUTOINCREMENT` | 保留原 ID 导入，导完后把每张表的 `AUTO_INCREMENT` 起点设成 `max(id)+1`，否则新数据会撞主键 |
| 雪花 ID（19 位） | 整数 | `BIGINT`；迁移工具全程用字符串或 `long`，**不能经过 JavaScript number** |
| JSON 字段 | 文本 | 写入前校验是合法 JSON，非法的记录进「异常清单」，不自动修 |
| 空值 | NULL 与空串都存在 | 原样保留，不做归一化 |
| 布尔/小整数 | 0/1 | 原样 |
| 字符集 | UTF-8 | 目标库 `utf8mb4` |
| 触发器 | 63 个模拟 `ON UPDATE` | **不迁移触发器**；MySQL 建表脚本自带 `ON UPDATE CURRENT_TIMESTAMP` |
| 凭据类字段 | 账号密码、节点凭据等 | 原样迁移（它们本来就在库里）；迁移日志里**不出现任何行内容** |

### 3.3 迁移流程（向导每一步都可单独重跑）

1. **预检（只读，不改任何东西）**：
   - 连接目标 MySQL，检查版本（要求 8.0+）、字符集、权限（需要建表）、目标库是否为空。
   - 扫描源库：表数、行数、JSON 合法性、超长字段（超过目标列长度）、孤儿数据。
   - 检查应用：没有执行中的任务、没有在途的云机操作。
   - 输出预检报告；**有阻塞项就不允许继续**。
2. **备份**：`app.sqlite` 用 `.backup` 复制一份（0600 权限），记下 SHA256。
3. **试迁移（dry-run）**：导入到目标库里的**临时前缀库**，不影响运行中的应用；跑完校验，出报告，然后可丢弃。**建议正式迁移前至少跑一次。**
4. **停写**：应用进入「迁移维护」状态，拒绝新的写请求和定时任务；等待在途请求结束。**停写窗口建议 30 分钟（预计实际 10 分钟内），见 §8.5；超时自动中止，不切换。**
5. **正式导入**：按表分批（每批 1000 行）、关闭外键检查、单表一个事务；记录每表的源行数、写入行数、耗时。
6. **校验**（任一项失败即中止，不切换）：
   - 每张表行数完全一致。
   - 每张表抽样 200 行（或全表，行数 ≤ 1000）做逐列比对。
   - 每张表主键最大值、自增起点一致。
   - 几个关键聚合对账：账号总数、任务总数、设备总数、各状态任务数。
7. **切换**：把 `runtime.json` 里 `db.mode` 改为 `mysql` 并保存连接信息，重启后端；沿用现有的「新配置起不来就自动还原」机制。
8. **冒烟**：登录、打开设备/账号/任务/调度中心页面，各取一条数据比对。
9. **保留源库**：SQLite 文件**保留不删**，改为只读备份，至少保留 30 天，界面上给出「回滚」入口。

### 3.4 回滚（已决：做反向导出）
- **切换前失败**：什么都没动，直接放弃，目标库里的数据可清掉。
- **切换后要回滚**：向导先做一次 **MySQL → SQLite 反向导出**（同一套引擎，方向相反，同样预检、校验），把切换后新增和修改的数据带回 SQLite，再把 `db.mode` 改回 `sqlite` 重启。回滚前同样先停写。
- 反向导出的额外规则：MySQL 里的 `datetime(3)` 毫秒部分按文本保留；SQLite 里需要的 63 个触发器由现有迁移重建，不从 MySQL 导出。
- 回滚完成后 MySQL 数据**保留不删**，便于对账。

### 3.5 估算与风险
- 导入耗时：几十万行以内，估计几分钟；**没有实测**。
- 停机窗口：预检和试迁移不停机；停写到切换完成预计 10 到 30 分钟（**估计值**）。
- 主要风险：方言遗漏（只能靠全量回归测试发现）、目标库缺表缺列、自增起点没设对、时区不一致导致时间偏 8 小时。

## 4. 文件存储：本地目录 → MinIO

### 4.1 流程
1. **预检**：连接 MinIO，检查凭据权限、三个桶是否存在（不存在则按配置的前缀创建）、容量是否足够。
2. **同步**：遍历本地 `storage/<桶>/<对象>`，按**原对象名**上传到同名桶；先比较大小和 ETag，已存在且一致的跳过，所以可以反复重跑（幂等）。
3. **校验**：对象数量一致；每个对象大小一致；抽样下载比对 SHA256。
4. **切换**：`storage.mode` 改为 `minio`，重启。
5. **保留本地目录**：不删，作为回滚来源，保留 30 天。

### 4.2 要点和风险
- 对象名必须与数据库里的完全一致，否则页面出现破图。同步工具不改名、不改大小写。
- 签名下载地址：本地模式用的是本机 HMAC 签名地址（密钥每次启动随机），MinIO 模式是预签名 URL，**切换后旧的、已缓存的签名地址会失效**，属预期现象。
- 同步和切换之间新增的文件：停写阶段已拦住，所以只需一次增量同步（同步 → 停写 → 再同步一次 → 切换）。
- 随安装包释放的应用图标会重复存在，不影响。
- 目前本机只有 38 个文件，但生产使用后素材可能很大，**同步需要支持断点续传和并发上传**。

## 5. 向导界面（设置页）

```
① 预检  →  ② 备份  →  ③ 试迁移  →  ④ 正式迁移  →  ⑤ 校验报告  →  ⑥ 切换并重启  →  ⑦ 回滚入口
```
- 每一步显示：进度、已用时间、每表行数对比、失败原因；日志里只有表名和数字，不出现行内容和凭据。
- 校验没通过，「切换」按钮保持禁用。
- 报告可以导出（JSON），便于留档。

## 6. 已可切换的两项：补充事项

**缓存（Redis）**：不迁移。补「切换前检查」：没有执行中的任务才允许；提示要重新登录。
**定时任务（XXL-JOB）**：目前只有 1 个本机动态任务（`liveRoomViewerMonitorJob`，每分钟）。方案：切换时由向导按本机 `lite_job` 在调度中心里**重建任务**，并把调度中心返回的新任务 ID 回写到引用它的表里。**哪些表存了调度任务 ID 需要逐个确认（`social_dispatch_event.job_id` 等），目前这些表里还没有数据，未验证。**

## 7. 实施拆分（建议顺序）

| 阶段 | 内容 | 产出 |
|---|---|---|
| P0 | 补齐 MySQL 建表脚本：standard 缺列、17 张 `sys_*`、Lite 新增 8 张（rx 已有） | 可在空 MySQL 上建出完整单库 |
| P1 | 消除方言（§3.1 A），加 MySQL 模式回归测试 | 同一套代码在两种库上测试都通过 |
| P2 | 迁移引擎：预检、导入、校验（先做命令行，不做界面） | 在测试 MySQL 上对真实数据 dry-run 一次 |
| P3 | 存储同步引擎（MinIO） | 本地 → MinIO 同步并校验 |
| P4 | 向导界面、切换与回滚、反向导出 | 设置页「数据库 / 存储」可切换 |
| P5 | 联调与验收：用真实数据全流程演练一遍 | 演练报告 |

P0、P1 是前置，P2 之后才能真正切。**没有测试用的 MySQL 和 MinIO 环境，P2 以后无法验证。**

## 8. 决策记录

已决（2026-12-08）：
1. **Lite 独有的 8 张表放 MySQL，数据一并迁移。**
2. **回滚做反向导出（MySQL → SQLite）。**
3. **MySQL 合成一个库。** 影响：三个数据源合并为一个；`@DS("rx")` 的 18 处与 `primary: gy_gateway` 全部指向同一个数据源（或去掉动态数据源路由，**哪种改动小需要在 P1 实测**）；库名沿用 `callfans-standard`，可配置。
4. **gy_gateway 不迁移**，菜单由 OneCloud 提供；`sys_*` 表仍随库迁移（原因见 §3.1 B）。rx 建表脚本已收到并入库。

仍需你提供：
- 一个测试用的 **MySQL 8** 实例和一个测试 **MinIO**（P2 起的所有验证都依赖它们；没有的话我可以先用本机 Docker 起一套，**但需要确认本机装了 Docker**）。

5. **停写窗口建议：30 分钟为上限，目标 10 分钟内。**
   - 依据：数据只有 21 MB、最大表约 1.1 万行，正式导入加校验预计几分钟；重启后端约 10 到 30 秒。（**均为估计，P2 dry-run 后用实测值修正**）
   - 为什么不更短：留出校验失败重试一次的余量；为什么不更长：数据量不需要，且停写期间设备上报、定时任务都会被拦。
   - 保证手段：试迁移（dry-run）先把耗时量出来，正式迁移前把「预计耗时」展示给用户确认；超过 30 分钟自动中止并保持 SQLite 运行，不会留半截状态。
   - 建议在没有执行中任务、业务低谷时做；数据量增长到几百万行后窗口会变长，到那时再引入增量同步。

## 9. 没有验证的内容

- 方言遗漏：只扫描了代码里的常见 SQLite 写法，没在 MySQL 上跑过。
- 导入耗时、停机时长：均为估计值。
- `sys_*` 与 Lite 新增表的 MySQL 类型：只能从 SQLite 基线反向生成，没有现网脚本可对照（rx 已对照一致）。
- XXL-JOB 任务 ID 回写涉及的表。
- MinIO 在你们环境里的版本和桶策略。


## 10. 测试环境与 P0 结果（2026-12-08，已完成）

### 测试环境（本机一次性，不碰任何现有数据）
- **MySQL 8.4.6**：官方 `mysql-8.4.6-macos15-arm64` 压缩包；监听 `127.0.0.1:13306`，数据目录 `/tmp/dbtest/data`，字符集 `utf8mb4_unicode_ci`。压缩包 SHA256 `56ac9150…ca10`（**没有对照官方公布的校验值**：官方下载页的校验值要在网页上取，我只记录了实际哈希）。
- **MinIO**：官方已**不再提供二进制下载**（下载地址返回 410，GitHub 发布也只有源码）。我用官方 Go 工具链（`go1.27.4`，校验值与 go.dev 公布的一致）从源码 `RELEASE.2025-10-15T17-29-55Z` 编译，监听 `127.0.0.1:19000`。Go 官方模块代理在本机连不上，改用 `goproxy.cn`，由 Go 校验和数据库验证模块。**这是一个社区之外的自编译版本，只用于测试，不要拿它做生产。**
- 起停：`scripts/dev/migration-test-env.sh start|stop|status`。MinIO 凭据每次随机生成，写在 `/tmp/dbtest/minio.cred`（0600），不进仓库。
- 注意：本机没有 Docker；这套环境在 `/tmp` 下，重启电脑后需要 `start` 一次。

### P0：目标库建表（已验证）
- 新增 `scripts/sqlite2mysql_ddl.py`：以 SQLite 现状为准反向生成 MySQL DDL，并报告与目标库已有表的列差异。
- 建库顺序（已在真实 MySQL 8.4 上执行通过）：`01_schema.sql`（standard 84 张）→ `06_ai_log.sql`、`07_app_form.sql`、`08_arm_max_concurrency.sql` → `09_rx_schema.sql`（rx 10 张）→ **`10_lite_schema.sql`（新增：48 张新表 + 对 13 张已有表补列）**。`03_i18n_columns.sql` 引用 gy_gateway 的菜单表，不再需要；`04`、`05` 的列已包含在 `01` 里，会报「列重复」，跳过。
- **结果：MySQL 142 张表、所有列与 SQLite 一一对应；MySQL 里没有会让 Lite 写入失败的多余 NOT NULL 列。**
- 发现并处理：
  1. 15 张已有表的 SQLite 比上游 MySQL 脚本**多列**（Lite 增量迁移和新版上游改过表），已用 `ALTER` 补齐。
  2. `platform_top_device` 的主键是 `TEXT`（Lite 自建），MySQL 不允许，规则化改为 `varchar(255)`。
  3. **V1 基线缺陷（未处理）：** `social_s_xhs_data_overview_traffic_analysis` 里混进了脚本表（`rpa_process`）的 14 个列（`rpa_id`、`flow`、`code` 等），该表为空、不影响运行，但会被带进 MySQL。建议后续在 SQLite 迁移里单独清掉。
  4. `10_lite_schema.sql` 里的 `ALTER` **不是幂等的**，只能在按上面顺序新建的空库上执行一次。
- 两处与现网不一致的小列：`social_account_tag.account_id`、`social_application_program_org.scheduling_engine` 只在 MySQL 有、SQLite 没有（MySQL 多出来的列，类型允许空，不影响写入，迁移时留空）。

## 11. P1 结果（2026-12-08，应用已能连 MySQL 启动）

**做了什么**
- 消除 SQLite 专用写法：`datetime('now','localtime')`（共 16 处）改成 `now()`（SQLite 里由兼容函数提供，MySQL 原生有）；`-60 seconds` 的比较改为 Java 传入时间参数；`INSERT OR REPLACE` 改 `REPLACE INTO`；`CAST(… AS INTEGER)` 改 `AS SIGNED`；`last_insert_rowid()` 改用 JDBC 返回的自增键；`PRAGMA optimize` 只在 SQLite 下执行。`strftime` 那 4 处本来就有 MySQL 分支（`TIMESTAMPDIFF`），不用改。
- 合库：新增 `MysqlDataSourceConfig`（`callfans.db.mode=mysql` 时用**单个** MySQL 库，默认库名 `callfans-standard`）；去掉 3 处 `gy_gateway.sys_user` 前缀。
- 凭据只来自运行时配置或启动参数，不写进默认配置，日志里不出现账号密码。

**验证了什么**
- 应用以 `callfans.db.mode=mysql` 连测试 MySQL 8.4 启动成功，启动日志里没有 SQL 报错。
- 改过的 5 类语句在真实 MySQL 上直接执行通过（REPLACE INTO、CAST AS SIGNED、时间参数比较、`update_time=now()`、自增主键）。
- SQLite 模式：单元测试无新增失败；新版部署后启动干净，无 SQL 报错。
- 全量测试对照合并前基线：mobile、social 的失败项与之前完全一致（均为早已存在）；`LocalJobSchedulerTest` 在整套并发运行时偶发失败，单独连跑 3 次都通过，是时间敏感用例，与本次改动无关。

**没验证 / 已知缺口**
- 启动只执行少量 SQL。大量业务查询（数据中心、调度中心、任务页）**还没在 MySQL 上跑过**，不能说「全部兼容」；P2 导入真实数据后要逐页回归。
- MyBatis 里是否还有只在 SQLite 下才成立的写法（例如 `ifnull`/`||` 字符串拼接/`group_concat` 的差异）我只做了关键字扫描，没有全量验证。
- 数据库切换在设置页仍是禁用的（`RuntimeConfigService` 仍拒绝 `db.mode=mysql`），要等 P4 的向导。

## 12. P2 结果（2026-12-08：迁移引擎完成，用真实数据 dry-run 通过）

### 交付
- 引擎 `framework/.../migration/DbMigrationEngine.java`（纯 JDBC，无 Spring 依赖，P4 向导直接复用）：`preCheck` / `migrate` / `verify`。
- 命令行 `MigrationCli`：`precheck | migrate [--truncate] | verify`，源库只读打开，密码走环境变量 `MIGRATION_MYSQL_PASSWORD`（不进命令行），报告文件权限 0600；退出码 0 通过 / 1 未通过 / 2 参数或连接错误。
- 建库脚本 `scripts/dev/build-mysql-schema.sh <mysql> <库名>`：按固定顺序建出完整单库，并统一排序规则。
- 回归工具 `scripts/dev/mapper_explain_check.py`：把全部 Mapper 的 `select` 渲染成最简分支，逐条对 MySQL 做 `EXPLAIN`。
- 引擎单元测试 6 条（转换规则、规范化口径）。

### dry-run 实测（数据：本机真实库的备份副本，44,565 行 / 142 张表 / 21 MB）
| 阶段 | 结果 |
|---|---|
| 预检 | 0.14 秒；正确拦下「目标表非空」（上游 `01` 脚本带种子数据，需显式 `--truncate`） |
| 导入 | **1.5 秒，44,565 / 44,565 行全部导入，0 失败** |
| 校验 | 1.3 秒，行数与每表内容摘要全部一致 |
| 反向测试 | 故意改坏 1 个值、删 1 行：校验报出「行数不一致」和「内容摘要不一致」，并**精确给出出错的主键**，退出码 1 |
| 自增起点 | 大 ID 表（19 位）起点正确设为 max+1 |
| 带真实数据启动应用 | 启动 8.7 秒，后台任务 75 秒内 0 个 SQL 异常 |

**停写窗口修正：** 本机数据导入加校验合计约 3 秒。含预检、备份、重启后端，**实测下限 1 分钟内**，30 分钟上限留给「几十倍数据 + 失败重试」足够。数据量增长后以 dry-run 实测为准。

### dry-run 发现的真实问题（都已处理）
| # | 问题 | 性质 | 处理 |
|---|---|---|---|
| 1 | `social_system_task_log.ai_log` 536 行是纯文本，MySQL 里是 JSON 列 | **上游潜在 bug**：`TaskExecutorService` 失败路径把「[标签] 原因」直接写进 JSON 列，SQLite 不挑所以没暴露，MySQL 会拒绝 | 迁移时存成 JSON 字符串（内容不丢，可校验）；**运行时改成走 `appendAiLog`（JSON 追加）** |
| 2 | `mobile_system_notify.dept_id` 10 行为 NULL，MySQL 列 NOT NULL 有默认值 | SQLite 比 MySQL 宽松 | 迁移时用列默认值，计数报告 |
| 3 | `social_dispatch_project.device_scope` 1 行为 NULL（NOT NULL 无默认，含义是「设备数量」） | 前端没传、SQLite 放过 | 迁移时按 0；**运行时新建项目缺省按 0** |
| 4 | `LiteAdbDeviceService` 用 `IS NOT (子查询)` | SQLite 专用的空值安全比较 | 改成 `COALESCE(...) <> COALESCE(...)` |
| 5 | 数据中心账号快照查询依赖 SQLite 的 `rowid`，Lite 配置固定走这条 | MySQL 下该查询返回空，**数据中心账号数据会空白** | 加 MySQL 分支（窗口函数，只对传入账号分区） |
| 6 | 一个库里混着 3 种排序规则（上游 84 张表自己就混） | 分库时不相遇，合库后字符串比较报 `Illegal mix of collations` | 建库最后一步统一成 `utf8mb4_unicode_ci` |
| 7 | `DynamicFormMapper#queryDynamicFormById` 查不存在的列 `form2`、`is_display_task` | 上游遗留，SQLite 和 MySQL 都会报错 | 去掉这两列 |

**未处理、已记录：** `SystemPlanMapper#list` 引用不存在的表 `social_task_comment`（上游建表脚本里也没有，SQLite 和 MySQL 都一样）。涉及计划详情的业务逻辑，需要你确认这个查询是否还在用。

### 没验证 / 已知缺口
- **Mapper 回归只覆盖了 54 条 select**（启发式渲染的最简分支；11 条失败里 8 条是渲染残留的假报错、2 条是上面 #7 和 `social_task_comment`、1 条见下）。注解式 SQL、MyBatis-Plus 条件构造、被略过的动态分支，**没有覆盖**。
- **没有登录态，没法在界面上逐页点**：应用的登录依赖 OneCloud 会话，沙箱里伪造不划算。所以「逐页回归」目前是接口之下的 SQL 级回归，不是界面回归。
- 数据只有 44 千行；性能数据（大表、索引命中）没有评估。
- MinIO 侧见 §13。

### 下一步
P5 用真实数据全流程演练；见 §14「没验证」。

## 13. P3 结果：存储同步引擎（本地目录 ⇄ MinIO）

代码：`StorageSyncEngine`（引擎，对象存储抽象成接口）、`MinioObjectStore`（MinIO 实现）、`StorageSyncCli`（命令行）、`StorageSyncEngineTest`（8 个单测，用内存对象存储，不依赖 MinIO）。

命令：`precheck | sync | verify | pull`，参数 `--source <storage 目录> --endpoint <地址> [--bucket-prefix p] [--concurrency 4] [--overwrite] [--verify-all] [--sample N] [--report out.json]`。凭据只走环境变量 `MIGRATION_MINIO_ACCESS_KEY` / `MIGRATION_MINIO_SECRET_KEY`（不进命令行、不进报告）。退出码 0 通过 / 1 有失败、冲突、不一致 / 2 参数或连接错误。

### 设计要点
| 点 | 做法 |
|---|---|
| 幂等 / 续传 | 远端已有同名对象且「大小 + SHA-256」一致则跳过。每个上传对象带 user metadata `sha256`；没有该元数据的（别处上传的）退化为 ETag 比 MD5。MinIO 单次 PUT 原子，不会留下半个对象，所以**重跑就是续传**，也就是增量同步（同步 → 停写 → 再同步一次） |
| 对象名 | 原样上传，不改名、不改大小写、不做 Unicode 归一化；非 NFC 的名字只提示。忽略 `.upload-*.tmp`、`.part`、`.DS_Store`，不跟随符号链接 |
| 冲突 | 同名但内容不同：默认**不覆盖**，记为冲突并失败；`--overwrite` 才覆盖 |
| 并发 / 大文件 | 线程池并发（默认 4）；大文件由 MinIO 客户端自动分片；瞬时网络错误指数退避重试 3 次；上传后再 stat 校验大小；上传前后比对本地大小，发现同步期间被改动就报错要求停写重跑 |
| 预检 | **只读**：不建桶不写对象；检查桶名合法、列桶权限、本地大小；S3 接口查不到 MinIO 剩余容量，只能提示人工确认 |
| 校验 | 逐对象比存在性与大小；SHA-256 默认抽检 max(20, 5%)，`--verify-all` 全量下载比对；远端比本地多只是提示 |
| 回滚 | `pull`：把远端有、本地缺（或大小不同）的对象拉回本地（临时文件 + 原子改名；对象名含 `../` 的拒绝写出桶目录）。切换后产生的新文件靠它带回 |
| 桶命名 | 远端桶 = 前缀为空时同名，否则 `<前缀>-<本地桶名>` |
| 报告 | 只含桶名、对象名、数量、字节数和**错误类别**（不含异常原文，避免带出地址、账号）；权限 0600；endpoint 是非回环的 `http://` 时输出明文传输提示 |

### 演练结果（本机测试 MinIO，真实 `~/CallFans/storage`，只读本地）
| 场景 | 结果 |
|---|---|
| 预检 | 38 个对象、1,470,333 字节，0.13 s；三个远端桶不存在 → 提示「同步时创建」，**没有建桶** |
| 同步 | 38 个全部上传，0.24 s，0 失败，桶自动创建 |
| 重跑 | 0 上传、38 跳过（幂等） |
| 全量 SHA-256 校验 | 38/38 通过 |
| 篡改 1 个远端对象（改 1 个字节，大小不变） | 校验精确报出该对象；再 sync 记为冲突、**不覆盖**；加 `--overwrite` 修复后校验通过 |
| 大文件 + 小文件 | 60 MB 文件（分片上传）+ 200 个小文件，并发 8，约 1 s；全量校验通过 |
| 回滚拉回 | 空目录 `pull` 拉回 201 个，60 MB 文件与原文件逐字节一致；再 `pull` 全部跳过；无残留临时文件 |
| 错误凭据 | 预检报「认证失败或无权限(InvalidAccessKeyId)」，不泄露任何凭据；所有报告里搜索不到访问密钥 / 密码 |

### 未做 / 已知缺口
- ~~运行时 MinIO 模式未实现~~、~~测试连接的桶前缀语义不一致~~：已在 P4 做完，见 §14。
- 容量只能人工确认；没做带宽限速；没在**真实内网 MinIO**（`172.25.1.217:9000`，按约定只由你在设置页填写）上跑过；没测 https 自签证书。
- 超大数据量（GB 级）只测了 60 MB 的分片，没有压测。
- 演练里在测试 MinIO 留下了 `cftest-*`、`cfbig*` 前缀的桶，属测试数据，可随 `/tmp/dbtest` 一起删。

## 14. P4 结果：设置页向导、切换与回滚

### 做了什么
| 模块 | 内容 |
|---|---|
| 运行时 MinIO 后端 | `OssUtil` 在 `callfans.storage.mode=minio` 时全部读写走 MinIO（`MinioBackend`）：读（含按字节范围）、写、复制、删除、存在判断、列目录、预签名下载地址；桶名 = `<前缀>-<桶名>`；写入时桶不存在自动创建；异常只带「桶/对象」不带地址和账号。本地模式行为不变 |
| 配置 | `runtime.json` 的 db / storage 现在会映射成 `callfans.db.mysql.*`、`callfans.storage.*` 并进入指纹（切换后设置页提示「待重启」）；`RuntimeConfigService.cutover / revertData` 是**唯一**能改 db / storage 模式的入口，普通「保存」仍拒绝改模式；「还原上一份快照」**不会**把数据模式悄悄改回去（否则会静默切回过期的 SQLite） |
| 建表 | `MysqlSchemaInstaller`：脚本随 jar 带（构建时从 `deploy/mysql/init` 复制，不手工维护第二份），只对**没有任何表的库**执行；库名改写；最后统一排序规则。注意两处坑：脚本带 BOM；mysqldump 把 `FOREIGN_KEY_CHECKS=0` 等会话设置放在 `/*!40014 … */` 注释里，Spring 的脚本执行器会当注释丢掉，已显式设置 |
| 反向导出 | `DbReverseExporter`：以切换前的备份副本为底，清空后从 MySQL 灌回，类型回转（时间→文本、bit→0/1、decimal→文本、MySQL float 按最短十进制表示），不碰 `flyway_schema_history`；导出后用同一个校验引擎比对 |
| 停写 | `MaintenanceGate`：打开后除迁移/设置接口外所有写请求返回 503；15 分钟自动解除防呆 |
| 向导后台 | `LiteMigrationService`（后台线程、同时只有一个任务）+ `/lite/migration/*`（仅本机回环 + 已登录；不接收任何凭据，连接信息取自已保存的设置）。步骤：预检、备份、试迁移、停写切换、回滚；每次任务写一份报告到 `~/CallFans/migration/`（0600，只含表名、数量、类别） |
| 界面 | 设置页新增「数据迁移向导」：四步列表（切换按钮要先完成一次试迁移才可点）、逐步进度与耗时、摘要、日志、报告文件名、成功后「重启后端使其生效」；高性能模式下只显示回滚。原来两张卡片上「待实施」标记和禁用的切换按钮已去掉；「测试连接」按三个映射后的桶检查 |

### 切换与回滚流程
- **切换**：停写 → 取 SQLite 一致性快照（`VACUUM INTO`）→ 建表（空库）→ 导入 → 校验 → 文件同步并全量 SHA-256 校验 → 确认源库在这期间没有新写入（SQLite `data_version` 前后一致；不一致自动重来，最多 3 次）→ 把快照存为切换前备份 → 写配置。**任何一步失败都不改配置并自动解除停写**。成功后保持只读，直到你点「重启后端」。
- **回滚**：停写 → 用切换前备份建新 SQLite → 从 MySQL 反向导出 → 校验一致 → 从 MinIO 拉回文件 → 把现有 SQLite 改名为 `app.sqlite.pre-rollback-<时间>`（连同 -wal/-shm，**不删除**）并换上新文件 → 配置改回标准。MySQL 和 MinIO 里的数据都不删。
- **目标库保护**：向导只清空「自己建的/自己灌过的」库（状态文件记录 主机:端口/库名）；别的非空库一律拒绝，预检就会报出来。

### 验证（本机测试 MySQL 8.4 + 自编译 MinIO，真实数据副本 44,565 行）
| 项 | 结果 |
|---|---|
| 向导全流程联调（`LiteMigrationServiceIT`，默认跳过，设环境变量才跑） | 预检 0.2 s → 备份 0.35 s → 试迁移 3.4 s（含建表 0.8 s、导入 1.4 s、校验 1.0 s）→ 再试迁移（清空重导）2.1 s → **正式切换 2.1 s**（停写→校验→改配置）→ 模拟切换后在 MySQL 里改数据、MinIO 里加文件 → **回滚 1.3 s**：新文件被拉回、改动保留在恢复出的 SQLite 里、旧 SQLite 改名保留、`integrity_check` ok、配置回到标准 |
| 它抓到的真问题 | ① 首次回滚校验报 `social_account_active` 全表不一致：MySQL `float` 12.4 被当 double 存成 12.3999996…，已修（并在测试里加了回归断言）；② 新建库里带建表脚本的种子数据导致「目标不为空」，已按「自己建的库归向导所有」处理；③ 建表脚本的 BOM 和 FOREIGN_KEY_CHECKS（见上） |
| MinIO 运行时后端（`OssUtilMinioIT`） | 中文带空格对象名读写、按字节范围读、预签名地址可直接下载、复制、删除、列目录、桶自动创建；MinIO 模式不创建本地存储目录 |
| 配置映射与护栏（单测） | 标准模式不覆盖任何属性；cutover 后映射 mysql/minio 属性且指纹变化；还原快照不改数据模式；普通保存拒绝改模式 |
| 以 MySQL+MinIO 模式启动完整应用 | 用 `runtime.json` 指向迁移后的库启动，日志确认「数据库=mysql，存储=minio」，没有创建本地 SQLite 文件，约 1 分钟后台任务 0 个 SQL 异常 |
| 前端 | 向导组件单测 5 个（切换按钮在试迁移前禁用、无连接信息全禁用、高性能模式只显示回滚、成功后出现重启按钮等）；改动文件无类型错误；前端已重新构建 |

### 没验证 / 已知缺口（如实）
- **没有在真实界面里点过一遍**：应用登录走 OneCloud 的 Keycloak（授权码 + PKCE），我这边没有可用的登录态，所以向导页面只做了组件单测，没做浏览器里的点击回归。**请你在自己的应用里点一遍（建议只点「预检」「备份」「试迁移」）**。
- **停写只拦 HTTP 写请求**；进程内的后台任务（定时任务、设备上报）不受它控制，靠「源库 data_version 前后一致，否则重来」兜底。后台任务一直在写时可能连续 3 次都不稳定而放弃切换（不会改任何东西）；重启前 / 回滚前的最后一小段（毫秒到秒级）后台写入仍可能丢，**已知残余窗口**，建议切换时避开任务密集时段。
- **回滚只对「切换前备份」是底**：切换后若应用升级过结构（SQLite 侧的 `SqliteSchemaMigrator` 会在重启时把恢复出的文件升到新版本，这是预期的）；MySQL 模式下**没有对应的结构升级机制**，升级应用后 MySQL 库结构要手工同步，这是遗留项。
- 备份和 `pre-rollback` 文件需要你自己按保留期清理（计划保留 30 天），没做自动清理。
- 没在真实内网 MySQL/MinIO 上跑；`http` 明文存储地址只提示不拦截；没压测大数据量。
- 冗余：`gy_gateway`、`callfans_rx` 两个库名字段仍在设置里（合成一个库后只用 `standard` 一项），界面上还没隐藏。
