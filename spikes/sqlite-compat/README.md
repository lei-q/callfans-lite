# SQLite 兼容性验证（spike）

目的：判断 backend 能否换到 SQLite（PLAN 阶段 2，风险最高的一项）。
方法：把 MySQL 的 DDL 转成 SQLite（`ddl2sqlite.py`，基线 + 增量 ALTER + 各模块 SQL），用 MyBatis 自己加载全部 Mapper XML 与注解式 Mapper，渲染动态 SQL（A=参数全非空、B=参数全空），在 SQLite 上 **prepareStatement**（只预编译不执行：语法、表、列、函数都会被检查）。DDL 里缺的表自动补「桩表」以便继续检查这些语句。
运行：`./run.sh`；结果见 `RESULT-generated.md`。

## 结果（2026-11-26，sqlite-jdbc 3.50.3.0）
- 语句 **245** 条（101 个 Mapper XML + 27 个注解式接口）：**190 条全部通过**，55 条至少一个变体失败，0 条无法渲染。
- 失败的分类（同一条语句可能同时落在多类）：
  | 类别 | 条数 | 说明 |
  |---|---|---|
  | `sysdate()` | 23 | 几乎都在 sso 模块的 sys_* Mapper |
  | `DATE_FORMAT` | 5 | |
  | `NOW()` | 2 | ingest |
  | `FIND_IN_SET` | 2 | sys_dept |
  | `GREATEST` | 1 | ingest（SQLite 的标量 `max(a,b)` 可替代） |
  | `INTERVAL n SECOND` / `TIMESTAMPDIFF(SECOND…)` | 3 | SQLite 把 SECOND 当列名 |
  | `ON DUPLICATE KEY UPDATE` | 2 | ingest，需改 `ON CONFLICT … DO UPDATE` |
  | `DELETE … LIMIT n` | 2 | ingest 清理过期数据 |
  | `TRUNCATE TABLE` | 2 | 改 `DELETE FROM` |
  | `DELETE/UPDATE 表 别名` | 2 | `delete from t ml where ml.x…`，SQLite 不支持 |
  | `ORDER BY` 写在 `UNION ALL` 之前 | 1 | SQLite 更严格 |
  | `INFORMATION_SCHEMA.COLUMNS` | 1 | 动态表单取表结构，要改成 `PRAGMA table_info` |
  | 跨库前缀 `gy_gateway.sys_user` | 2 | 三库合一后要去掉前缀 |
  | 缺列 / 缺表（DDL 漂移） | 约 6 | `form2`、`actives` 等；见下 |
  | 渲染参数造成的假阳性 | 若干 | 空参数下 `insert into t` / `update t where` 是空的，MySQL 同样不合法 |
- **大头是函数，不是语法**：用 SQLite 自定义函数（`sqlite-jdbc` 的 `Function.create`，每个连接注册一次）补 `sysdate/now/date_format/find_in_set/greatest` 就能消掉约 33 条；其余约十几条需要改 SQL 并按 `databaseId` 提供 sqlite 变体。

## 重要发现：仓库里的 DDL 不完整、有漂移
1. **没有 sso / gy_gateway 库的 DDL**：`sys_user / sys_menu / sys_role / sys_dept / sys_dict_* / sys_config / sys_post / sys_notice / sys_oper_log / sys_logininfor / sys_user_role / sys_role_menu / sys_role_dept / sys_user_post / sys_app / gateway_route`（16 张）在仓库任何 `.sql` 里都找不到。**建 Lite 库前必须从现网导出。**
2. 6 张被代码使用的 social 表没有 DDL：`social_task_comment / follow / like / nurturing / posting`、`social_post_metrics`。
3. 调度中心与矩阵的表也缺：`social_dispatch_water_level_log / job_task / dashboard_metric_config`、`social_workstation_project`（增量脚本里有 ALTER，但没有 CREATE）。
4. `01_schema.sql` 与模块内的 `social.sql / mobile.sql` 列定义不一致（模块内的是旧版，如 mobile 少 `dept_id / version`），`social_system_task.project_name` 只在增量脚本里。**以「基线 + 增量」为准**。
5. 基线转换时忽略了 4 个外键。

## 没有覆盖到的（不能因为「预编译通过」就认为迁移完成）
- **MyBatis-Plus 的 BaseMapper 自动生成的 CRUD**（调度中心等大量表只用它）、分页插件的方言、`@TableId` 自增回填、JSON 类型处理器。
- **运行期语义差异**：MySQL 默认大小写不敏感的比较（`utf8mb4_unicode_ci`）在 SQLite 里是区分大小写的；`CONCAT` 遇 NULL 的结果不同；`CAST(x AS UNSIGNED)`；`DATETIME` 的存储与时区（`CURRENT_TIMESTAMP` 在 SQLite 是 UTC）；sqlite-jdbc 对 `Date` 的默认存储是整数毫秒，需配置成文本。
- 并发：SQLite 单写者（PLAN 已列风险）；`ON UPDATE CURRENT_TIMESTAMP` 的 47 处需用字段填充器。
- 多数据源（`@DS`）合并为单库的改造。
- 数据迁移（MySQL → SQLite）本身。

---
## 用现网导出的完整 DDL 重跑（2026-11-26，你从三个库导出的 `CREATE TABLE`，共 137 张、去掉 2 张 `_cf_bak_` 备份表 = 135 张）
运行：`PROD_DDL_DIR=<目录> ./run.sh`（目录里放 `callfans-standard.txt / gy_gateway.txt / callfans_rx.txt`；原始导出是 RTF，用 `textutil -convert txt` 转成文本）。
- **245 条语句：191 条通过，54 条失败**（仓库 DDL 版本是 190 / 55，见 `RESULT-repo-ddl.md`）。失败的分类与前面基本相同：函数（`sysdate` 23、`DATE_FORMAT` 5、`NOW` 2、`FIND_IN_SET` 2、`GREATEST` 1）、方言语法（`ON DUPLICATE KEY` 2、`DELETE…LIMIT` 2、`TRUNCATE` 2、`DELETE/UPDATE 表 别名` 2、`INTERVAL n SECOND` 3、`UNION` 后 `ORDER BY` 1、`INFORMATION_SCHEMA` 1、跨库前缀 `gy_gateway.` 2）。
- **仓库 DDL 与现网的差距（已量化）**：现网 135 张表，仓库 DDL 只覆盖 101 张；**现网有而仓库没有的 35 张**（`sys_*`/`gateway_route`/`gen_*` 等 sso 表、调度中心 8 张、矩阵项目 2 张、`mobile_cloud_phone`、`mobile_cloud_adb_tunnel_log` 等）；**仅仓库有的 1 张**（`mobile_mobile_device`）；**18 张表两边列不同**（例如现网 `social_dispatch_event` 多 4 列、`social_account` 多 `verified_key / verified_link`、`mobile_arm_server` 多 `max_concurrency`）。
- **代码引用了现网没有的东西**（`test` 分支比现网新，或是死代码）：5 张表 `social_task_comment / follow / like / nurturing / posting`，列 `social_app_form.form2`、`actives`（舆情分析查询）。这些语句在现网 MySQL 上同样会失败，上线前要先确认。
- **新增的结构问题**：`sys_job` 是「自增列 + 联合主键」（`PRIMARY KEY (job_id, job_name, job_group)`），SQLite 不支持；转换时改成自增主键 + 唯一索引。
- **现网字符集**：列的排序规则全是大小写不敏感的（`utf8mb4_unicode_ci` 358 处、`general_ci` 285 处、`0900_ai_ci` 95 处）。**所以「SQLite 默认区分大小写」的风险适用于几乎所有字符串列的 `=` / `IN` / 唯一索引**；对策是给相关列加 `COLLATE NOCASE`（仅 ASCII）或在应用层规范化，需要逐列判断，**本次没做**。

---
## SQLite 兼容层（已实现，2026-11-26）
代码在 `backend/framework/.../db/sqlite/` 与 Mapper 改动，**对 MySQL 模式无影响**（见下「回归证据」）。

| 配置（现网 DDL，245 条语句） | 全部变体通过 | 有失败 |
|---|---|---|
| 仅换表结构（含 `MaterialLibrary` 去别名的 2 条） | 193 | 52 |
| + MySQL 兼容函数（`sysdate / now / date_format / find_in_set / greatest / least / concat / curdate`） | 224 | 21 |
| + `databaseId=sqlite` 变体与 `_databaseId` 分支 | **234** | **11** |

**剩下的 11 条都不是 SQLite 不兼容**：
- 空参数变体渲染出的残缺 SQL（MySQL 同样不合法）6 条：`insertGatewayRoute / insertSysApp / updateGatewayRoute / updateSysApp / selectHotPostDataByIds / MobileDeviceMapper.page`（`page` 的完整变体已通过）；
- 检查程序自己的参数造成 2 条：`selectOtherPostDataPage`（`no such column: k`）、`insertUser`（列与值个数不一致）；
- 潜在 bug 1 条：`InternetPublicOpinionAnalysisMapper.pageList` 在 `lockIds` 与 `sortFields` 同时存在时会生成「`ORDER BY` 在 `UNION ALL` 之前」，**MySQL 同样不合法**；
- **代码引用了现网没有的列** 2 条：`DynamicFormMapper.queryDynamicFormById`（`form2`）、`selectAnalysisPage`（`actives`）。

### 组成
| 部分 | 做法 |
|---|---|
| 函数 | `MysqlCompatFunctions`：每个连接注册。语义以 MySQL 为准——任一参数为 NULL 则返回 NULL（含 `concat`，**覆盖 SQLite 自带的 `concat`**，否则 `LIKE concat('%', NULL, '%')` 会匹配全部）；`now/sysdate` 用业务时区（`-Dcallfans.timezone`，默认 JVM 时区），格式 `yyyy-MM-dd HH:mm:ss` |
| 连接 | `LiteSqliteDataSource`：WAL、`synchronous=NORMAL`、`busy_timeout=10s`、日期按文本存成 `yyyy-MM-dd HH:mm:ss`（sqlite-jdbc 默认存整数毫秒，会与 MySQL 导入的文本时间混在一起） |
| 时间类型 | **发现 sqlite-jdbc 把 `LocalDateTime` 存成 `2026-03-07T08:09:10`（带 T）**，与 MySQL 风格文本比较时同一天内会判错（空格 < `T`）。`SqliteLocalDateTimeTypeHandler` 统一成空格形式并有测试 |
| 语句变体 | `databaseId`：`SqliteLiteMybatisConfig`（仅 `callfans.db.mode=sqlite` 时生效）提供 `DatabaseIdProvider`；XML 内用 `<choose><when test="_databaseId == 'sqlite'">` 改小段，不复制整条语句 |
| 改写的语句 | `TIMESTAMPDIFF(SECOND…)` 4 处、`DATE_ADD(…INTERVAL 1 DAY)` 4 处、`gy_gateway.sys_user` 3 处、`TRUNCATE` 2 处、`INFORMATION_SCHEMA` 1 处；`DELETE/UPDATE 表别名` 2 条改成无别名（MySQL 同样合法）；ingest 的 4 条注解 SQL（`ON DUPLICATE KEY` ×2、`DELETE … LIMIT` ×2）移到 `mapper/ingest/*.xml`，MySQL 与 SQLite 各一份 |

### 回归证据（MySQL 模式没被改坏）
把原工程 `test` 分支和改后的 backend 都在 `databaseId=null` 下渲染：**共同的 318 个语句变体里只有 3 个 SQL 文本不同，且都是 `MaterialLibrary` 的去别名**（有意的）；其余完全一致。ingest 的 4 条从注解移到 XML 的语句，MySQL 变体文本与原注解逐字一致（人工对照）。
测试：`MysqlCompatFunctionsTest` 10 项（`date_format` 各格式符、`find_in_set`、`greatest/least`、`concat` 的 NULL 语义、`now()` 与 UTC 的差异、Date 与 LocalDateTime 的存储形式与比较）全部通过。

### 仍未做 / 未验证
- **没有接入真实的数据源**：`dynamic-datasource` 三个库合一、`@DS` 注解、Druid 连接池换 SQLite、MyBatis-Plus 分页插件的 SQLite 方言——这是阶段 2 的主体。
- **没有执行过这些语句**（只预编译）；`ON CONFLICT` 版本的 upsert 没有在真数据上跑。
- **大小写不敏感**：现网所有字符串列都是 `_ci` 排序规则，SQLite 默认区分大小写，**需逐列加 `COLLATE NOCASE` 或应用层规范化，没做**。
- `CAST(x AS UNSIGNED)`、`GROUP_CONCAT`、`LENGTH`（MySQL 按字节、SQLite 按字符）、整数除法等运行期差异没逐个核对。
- MyBatis-Plus `BaseMapper` 自动生成的 CRUD 没覆盖；`ON UPDATE CURRENT_TIMESTAMP`（47 处）需字段填充器。
- `DynamicFormMapper.queryDynamicFormTable` 的 SQLite 版本保持与原语句一致地查 `system_task`（现网并无此表名，原语句在现网也返回空），**没有「修正」成真实表名**。

---
## SQLite 数据源已接入（2026-11-26）
`callfans.db.mode=sqlite` 时，单个 SQLite 文件代替原来的三个 MySQL 库；`application-lite.yaml` 已把它与内置 Redis 一起打开。

| 部分 | 实现 |
|---|---|
| 数据源 | `SqliteDataSourceConfig`：`LiteSqliteDataSource`（WAL、日期文本、MySQL 兼容函数）外面包 HikariCP（默认 8 个连接）；文件默认 `~/CallFans/db/app.sqlite` |
| 关闭多数据源 | `spring.datasource.dynamic.enabled=false`：`@DS("callfans-standard" / "gy_gateway" / "rx" / "social_media")` 共 257 处注解不再起作用，全部语句走这一个库（三库表名不冲突，已核对） |
| 建库与升级 | `SqliteSchemaMigrator`：执行 `db/sqlite/V<n>__*.sql`，用 `PRAGMA user_version` 记版本；每个脚本一个事务，失败整体回滚、应用不启动。`V1__baseline.sql` 由 `ddl2sqlite.py` 从现网表结构生成（135 张表、152 个索引、63 个触发器，不含数据） |
| 时间默认值 | MySQL 的 `DEFAULT CURRENT_TIMESTAMP` 在 SQLite 里是 UTC，会与应用写入的本地时间混用，所以改为 `datetime('now','localtime')` |
| `ON UPDATE CURRENT_TIMESTAMP` | 63 处改成触发器（仅当该列没被显式修改时才刷新，与 MySQL 一致） |
| 分页 | `MybatisPlusConfig` 按 `callfans.db.mode` 选 `DbType.SQLITE` |
| 联合主键含自增列 | `sys_job` 改为自增主键 + 唯一索引 |

### 验证
- `SqliteDataSourceConfigTest`（3 项）：空库建出 135 张表、63 个触发器、WAL；重启不重复建表且数据保留；默认时间是本地时间、触发器语义正确；基线中途失败整体回滚且版本不推进。
- **`SqliteRealExecutionTest`（8 项，在真实 SQLite 上真正执行 Mapper）**：`sysdate()` 写入与 `date_format` 区间过滤、`TRUNCATE` 替代、两条 `ON CONFLICT` upsert（累加、NULL 不覆盖、较早时间不回退）、`DELETE … LIMIT` 分批删除、去别名后的删除、MyBatis-Plus 的增删改查与 **SQLite 分页**、核心的设备分页大查询（空表上执行完整的多表 JOIN）。
- **整个 admin 应用在 lite profile 下能启动**（内置 Redis + SQLite + 全部 Mapper）：约 8.5 秒起来，没有 ERROR，`/actuator/health` 与验证码接口返回 200；日志里的 WARN 都是原有的（如 `RxHeartbeatDailyDO` 没有 `@TableId`）。

### 还没做
- **种子数据**：库是空的——没有菜单（`sys_menu`）、字典（`sys_dict_*`）、角色、管理员，所以现在无法登录。需要从现网导出这些「配置类」数据，或在首次向导里生成（PLAN 已定「首次向导创建管理员」「云账号登录」）。
- 大小写不敏感的逐列处理；`CAST(x AS UNSIGNED)`、`LENGTH` 等运行期差异；MySQL 到 SQLite 的数据迁移；单写者并发压力。
- 应用收到 SIGTERM 后 6 秒仍未退出（内置 Redis 已被正常关闭），需要查是哪个组件拖住了 JVM。
- 其余中间件仍未替换：XXL-JOB、MinIO/OSS、`@Scheduled` 之外的定时（阶段 1 的 2、3 项）。

---
## 种子数据与首次登录（2026-11-26）

### 种子数据（`V2` / `V3`，随首次建库自动执行）
| 脚本 | 内容 | 来源 |
|---|---|---|
| `V2__seed_core.sql` | 根部门（100）、超级管理员角色（`admin`，role_id=1）、3 条 `sys_config`（关验证码、关自助注册、IP 黑名单为空） | 手写；**不含任何用户、口令、密钥** |
| `V3__seed_config.sql` | **20 个应用（平台）**、**93 个任务类型表单**、**52 个运营商** | 仓库里的 MySQL 导出（`db/5-…`、`db/6-…`），用 `scripts/mysql_inserts2sqlite.py` 转换 |

转换工具要点：按 MySQL 字符串规则解析（`\'`、`\n` 等）；列取「INSERT 自带列清单或同文件 CREATE TABLE」与「现网表结构」的交集——旧导出可以安全灌进新表结构（运营商的 `is_deleted` 列现网已没有，被丢弃）；`--sanitize-urls` 把 logo 地址里的内网主机（`192.168.9.43`、`10.17.1.51`、`172.25.1.213:8889`、`10.0.3.223:8045`、`nginx-sc`）改成相对路径。校验：行数 20 / 93 / 52 与源一致；93 个表单里 80 个非空 `form` JSON 全部能解析；没有反斜杠残留。
**局限**：来源是 **2026-07-27** 的导出，可能落后于现网；**图片文件没有随包**，应用图标会显示不出来；**没有菜单（`sys_menu`）和字典**——仓库里的 `02_data.sql` 只有 177 条对现有 `sys_menu` 的 UPDATE，而且中文已是乱码（UTF-8 被当 GBK 读过再存），所以没有采用。Lite 的新前端菜单是静态的，超管不依赖菜单权限（`*:*:*`），但**字典**（`/social/dict/pull-array`）仍需要从现网导出配置类数据。

### 首次初始化与登录
- `POST /lite/setup`：只在 `sys_user` 为空时可用，由使用者**自己设置**超级管理员账号和口令（口令 10–72 字节、含字母和数字；用户名 3–30 位），创建 `user_id=1`（沿用「userId==1 即超管」）+ 角色关联；BCrypt 存储。只接受回环地址的请求，lite profile 里 `server.address=127.0.0.1`；成功一次后永远返回 409（并发时靠 `user_id=1` 主键冲突兜底）。`GET /lite/setup/status` 返回是否已初始化。
- **这是过渡方案**：与你已定的「云账号即登录、不再有本地管理员密码」（`登录注册对接方案.md`）冲突，原因是云登录依赖平台侧新建 desktop client，目前被阻塞。云登录上线后，首个云账号映射成 `user_id=1`，本接口退役。
- 验证码：lite 种子关闭（桌面版只监听本机）。

### 发现并移除的后门
`SysLoginService.login` 里有硬编码：**用户名 `trapdoor` + 密码 `trapdoor` 直接签发 `user_id=1`、权限 `*:*:*` 的令牌**，不查数据库、不校验验证码。git 历史里是提交「修改登录过滤trapdoor用户」，当前在 `test` 在内的多个分支上。**Lite 副本里已删除**（有端到端用例确认它不再可用）。**原工程（`callfans-standard`）没有动，请你自行评估生产环境是否存在并处理。**

### 验证
`scripts/e2e-first-login.sh <redis-server>`：全新数据目录 → 启动 admin（lite profile）→ 18 项检查**全部通过**：初始化前无人能登录、`trapdoor` 不可用、弱口令 / 非法用户名被拒、创建管理员、不能重复初始化、BCrypt、错误口令失败、正确口令拿令牌、`getInfo` 为 `admin` 角色且 `*:*:*`、带令牌访问受保护接口、不带令牌被拒、种子应用 20 个、只监听 127.0.0.1。

### 仍然没做
- 字典与其它配置类数据（需要现网导出）；应用图标图片；
- 云账号登录（过渡方案之后）；多用户与角色管理；
- 其它中间件（XXL-JOB、MinIO/OSS）；SIGTERM 后 JVM 不退出；逐列大小写规则；数据迁移。
