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
