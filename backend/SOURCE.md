# 来源
复制自 callfans-standard 的 test 分支（只读导出，原工程未改动）。
提交：f1d86fb5272550b0226a3d1768e0b14c0651d619
导出日期：2026-11-26
此目录是 Lite 的独立副本，之后的改动只在这里做；原工程的上游更新如何同步尚未决定（PLAN §12）。

## 基线（未改动任何源码时）
- 构建：`source scripts/dev-env.sh && cd backend && mvn -o -q -DskipTests compile`（IntelliJ 自带 JDK 21 + Maven，离线，用本机 ~/.m2 缓存）。
- 结果：2026-11-26 全模块编译通过（exit=0）。**只验证了编译，没有启动、没有跑测试。**
- 规模：Java 2442 个、Mapper XML 100 个。
- 直连统计：`redisTemplate` 531 行 / 56 个文件；Redisson 8 个文件；`RedisScript` 5 个文件；`@XxlJob` 21 处；TDengine 5 个文件。

## 同步记录
- 2026-12-02：从 gitee callfans-standard `test` 同步到 94fd08850164b059095553b7fc73fd3f19a9f2e4（基线 f1d86fb5 → 该提交，78 个提交）。
  做法：以 f1d86fb5 为基线做三方合并（Lite 没改过的文件直接取上游，Lite 改过的合并）；`deploy/`、`Jenkinsfile`、MySQL 的 `db/*.sql` 不带，库表变更手工转成 SQLite 迁移 V18。
  没带：上游 application.yaml 里的 RocketMQ / XXL-Job 配置（含登录 cookie，Lite 不用）。
  Lite 里保留的改动：Feishu 读本机 feishu.json、UploadFile 缺图占位、JWT 放行 /auth/cloud/、数据中心 SQL 聚合重构（并补入上游新增的累计点赞/收藏）。
- 同日对照的 callfans-platform `test`：9dee89125542acf4c696e13a105e85d3a309222d；callfans-platform-web `test`：ff6f4b3c0722a9aafc9be05420299ca6327aed6d（该分支停在 2026-11-17，比 12-01 的构建包旧，且没有飞书管理页，未合并）。
- 2026-12-08：从 gitee callfans-standard `test` 同步到 efecc8736a638f72c7af686006b2c7387465ea86（基线 94fd0885 → 该提交，30 个提交）。
  做法同上（三方合并）：Lite 没改过的直接取上游，改过的合并；UploadFile 合并时保留 Lite 的缺图占位并采用上游的视频 Range 支持；`db/30`（业务场景新增「日常任务」）转成 SQLite 迁移 V25（只改还是旧默认值的行）；`deploy/`、`docs/` 不带。
  没带：上游 revert 掉的「任务记录按账号集合筛选」本来就是净零。
- 同日对照 callfans-platform `test` 20e1a981e1587abbac8d46e5376eac9eec7e17a6：新增的「模型配置」在 license 模块 + 独立库 plat_form 里，Lite 没有对应模块，上游 platform-web 也没有页面，未合并。
- 2026-12-14：从 gitee callfans-standard `test` 同步到 88199fb03（基线 efecc873 → 该提交，74 个提交）。
  新增功能：站内通知中心（N1–N9 扫描、收件人/角标/深链、WebSocket 推送）、内容合规（词库匹配 + AI 复核 + 反馈回传）、云机 ADB 会话冲突接管、设备文案统一、日程 last_trigger_time。`admin/Dockerfile`、`mobile/social.sql` 等随上游更新，`deploy/`、`db/*.sql` 不带。
  库表变更转成 SQLite 迁移：V27（mobile_notice / mobile_notice_recipient / mobile_notice_event）、V28（social_system_task_schedule.last_trigger_time）、V29（mobile_system_notify.msg_id 回填 + 唯一索引）、V30（social_compliance_feedback + 应用地区/镜像区域枚举化）。
  Lite 适配：
  - `NoticeEventMapper` 的 `INSERT IGNORE` 改成 MySQL/SQLite 都支持的 `INSERT ... SELECT ... WHERE NOT EXISTS`（event_id 唯一索引仍兜底并发）。
  - N5 许可证扫描读平台的 `plat_form` 库，Lite 单库没有这张表，用 `notice.n5-license-scan-enabled: false`（application-lite.yaml）关掉，避免每天一条失败日志。
  - AI 复核复用 `PlatformConfigClient` 读平台配置中心（`feishu.config.baseUrl`）：离线/未连平台时 AI 复核会给出「连接平台配置中心失败」的业务提示，词库匹配与前端交互不受影响。
  - 保留 Lite 的改动：Feishu 读本机 feishu.json、UploadFile 缺图占位、JWT 放行 /auth/cloud/、数据中心 SQL 聚合重构、评论记录终态同步收口到 DispatchCommentRecordStateService（含 RC 入场保留）、云机被拒原因兼容 message/reason 老字段。
- 同日对照 callfans-platform `test` 94cbe56（9dee8912 → 94cbe56，15 个提交）：仍是 license 模块（多供应商模型配置、设备地区本地化）与 platform-management 的自动关联日志，Lite 没有 license 模块，未合并。
- 同日对照 platformweb = gitee callfans-platform-admin `test` a647d09：平台后台自己的 SPA，Lite 前端来自 social-media-web-vue3，未合并。
- 2026-12-21：从 gitee callfans-standard `test` 同步到 13da1b386（基线 88199fb03 → 该提交，39 个提交）。
  新增功能：脚本执行优先级（高/中/低，板卡队列按优先级出队 + 派发窗口）、任务批量取消、任务失败原因补查与汇总（Q22/Q35）、代理连通性校验与网络续费指定到期时间、视频封面生成与预览错误处理（Q11）、素材/任务预览修正、AIBOX APK 安装后自动授予运行时权限、设备指纹脚本 ICCID 修正。
  做法同前（三方合并）：Lite 没改过的直接取上游，改过的合并；`deploy/`、`docs/`、`Jenkinsfile`、`.gitlab-ci.yml`、`db/*.sql` 不带。
  库表变更转成 SQLite 迁移 V39：`social_app_form` / `social_application_program_org` / `social_system_task` / `social_dispatch_job_task` 新增 `priority`（默认 4）。
  Lite 适配：
  - UploadFile 合并上游视频 Range、封面预览与预览错误处理，但 Lite 无 `MinioClient`，改用 `OssUtil.statObject`（本地目录/MinIO 双模式）实现对象元信息查询；保留缺图占位。
  - `UploadFilePreviewTest` 改测 Lite 的 `OssUtil.statObject`；其余上游新增单测随文件带入。
- 同日对照 callfans-platform `test` 720191b（94cbe56 → 720191b，4 个提交）：
  - 动态表单/应用脚本优先级字段（`AppFormDTO` / `ApplicationProgram` / `DynamicFormDTO` / `DynamicFormVO`）在 Lite 侧已随 standard 同步进 `DynamicFormDTO` / `DynamicFormVO` / `ApplicationProgram` 并连通本机 `/platform/dynamic/form`；
  - `ModelAutomationServiceImpl` 改本地 JSON 属于平台 license 模块，Lite 没有该模块，不适用。
- 同日对照 platformweb = gitee callfans-platform-admin `test` 8b09690e（a647d09f → 8b09690e，17 个提交）：Lite 的 Platform 页面是自己重写的 Lite 版，按功能手工带入：应用管理脚本执行优先级配置、AIBOX 无效设备 IP 隐藏（`device-ip-display` + DeviceBoard/ContainerPool）、AppIcon 扩展图标导出；iconfont 资源与 socialweb 同步已更新。关联中心 Q01 统计口径 / 模型管理配置表单在 Lite 后端已按统一口径实现或 Lite 无对应页面，未逐行移植。

- 2026-12-21：补齐 platform `2026-12-11-v0.9.5` 中此前漏带的关联中心执行记录后端：`auto_associate_log` 表（Lite SQLite 迁移 V41），`/platform/asset/auto-associate/log`、`/page`、`/{id}` 接口（`PlatformAutoAssociateLogService`），供前端记录自动关联与正式启用过程。platform 的模型管理仍位于 license 模块，Lite 无该模块未合并。

- 2026-12-24：从 gitee callfans-standard `test` 同步到 6ffefa35c（基线 13da1b386 → 该提交，42 个提交）。
  新增：AIBOX 批量开机异步受理/进度轮询/槽位租约、设备权限收口（普通用户仅见已分配设备）、批量登录按「登录」业务场景匹配脚本、RPA 登录终态回调与账号登录自动回填、账号导入二次验证列（verified_link/verified_key）、模型自动化配置环境变量透传、AIBOX 重置/一键新机黑洞代理、投屏矩阵未分配设备可见性等。
  Lite 适配：SecurityConfig 保留飞书回调、平台账号登录、集群 /team/**，并加入上游登录终态匿名回调 `/social/account/login/callback`；admin/pom.xml 不带入 license-api 依赖（Lite 无 license 模块）；i18n 合并保留 Lite 既有词条；`social_account.job_id` 索引转成 SQLite 迁移 V44（verified 两列 V1 基线已有）。
- 2026-12-24 对照：gitee callfans-platform-admin / callfans-platform 最新 tag 仍为 `2026-12-11-v0.9.5`（此前已同步）；最新 test 分支有「正式启用改为异步任务并新增任务中心」(`7e175209` / `49682df`) 与模型管理环境变量导入导出 (`21aa0498` / `53395ce`) 等未打 tag 提交，本次未合并，待确认是否接入 Lite。

- 2026-12-24（tag 2026-12-24-v0.9.5.1）：
  - callfans-standard：tag 指向 188f77d44，工作树与已同步的 6ffefa35c 完全一致（main 合并 test，无新增源码差异），无需再合并。
  - callfans-platform `2026-12-24-v0.9.5.1`（8a99d7a2，platform-management + license-core）：
    - 关联中心「正式启用」改为异步任务：新增 SQLite 迁移 V45 `association_enable_task`；新增 `PlatformAssociationEnableTaskService` / `PlatformAssociationEnableConfig` / `PlatformAssociationEnableTaskServiceTest`；`POST /platform/asset/enable` 改为提交任务返回 taskId，新增 `GET /platform/asset/enable/tasks/{taskId}` 与 `GET /platform/asset/enable/tasks`；后台逐设备执行账号绑定/代理绑定/代理启用、进度落库、失败回滚、重启恢复 UNKNOWN、终态写 OFFICIAL_ENABLE 审计日志（`PlatformAutoAssociateLogService.save(body, operator)` 支持后台线程带提交人快照）。
    - `PlatformAssetService` 增加账号/代理绑定与启用原子操作，供异步任务分步执行和回滚；批量续费透传指定到期时间 `expirationTime`（与上游 `MobileNetworkRenewDTO` 对齐）。
    - 移除全部 license 相关代码：删除 `NoticeN5LicenseScanJob`、`NoticeLicenseMapper`、`LicenseCustomerTypeEnum`、`AuthorizationTypeEnum`，清理 `NoticeCenterServiceImpl` 中 LICENSE_* 分支、`application-lite.yaml` 中 `notice.n5-license-scan-enabled`，以及 FeishuOAuthController/NotifyEvent 中的 license 注释。
    - 未合并：platform 的 license 模块（license 校验/到期/客户/模型供应商等多供应商模型管理及自动配置环境变量导入导出）。Lite 没有 modelManage 页面，也没有 `/config/model/*` 平台配置端点；该部分依赖已移除的 license 模块，不适用。
