# CALLFANS 标准版发版与升级方案（docker compose + 服务器版本台账）

> 版本：v0.5（单环境简化：固定 172.25.1.214，不再区分 dev/test） | 日期：2026-11-23
> 范围：Jenkins 上的 `callfans-admin`、`callfans-platform` 两个 Job
> 已确认：版本号用时间戳 `YYYYMMDD_HHMMSS`；回滚默认只回代码与配置；只保留 3 个版本；不做 DB 备份留存；admin 端口按 8080；Jenkins SSH 凭据已具备；platform 仓库位于 `D:\workspace-open\callfans-platform`
> 版本判定口径（v0.5）：**以各服务镜像键 `*_IMAGE` 为准**；`.env` 的 `VER` 只是“最近一次部署时间戳”，用于展示与回滚点命名，不参与任何新旧/首次安装/可升级判断。
> 已核对：服务器 `install.sh / upgrade.sh / rollback.sh` 原文（v0.3 起以脚本实际行为为准）
> 仍待补：服务器 `docker-compose.yml` 原文（用于确认项目名、网络名与挂载）

---

## 0. 一句话结论

沿用服务器脚本**已经实现**的机制：固定产品目录 `ROOT_DIR` + 外置数据目录 `DATA_ROOT` + 单一活动配置 `.env` + 版本台账 `DATA_ROOT/.callfans/versions.json` + 回滚点 `DATA_ROOT/.callfans/rollback/<时间戳>__from-<旧>__to-<新>/`。
Jenkins 只负责构建、打时间戳 tag、推送 Harbor；部署阶段在服务器上先把镜像拉取并 retag 成短名，再调用 `install.sh / upgrade.sh / rollback.sh` 写入 `.env` 的镜像 tag 并重建受影响服务（`VER` 仅作为最近一次部署时间戳一并写入，不做版本判定）。
**不存在 `releases/<版本>` 目录、`current/previous` 软链**，v0.2 中这部分设计不再采用。

---

## 1. 现状盘点

### 1.1 仓库侧

| 文件 | 现状 | 与本次改造的关系 |
| --- | --- | --- |
| `Jenkinsfile`（根目录，仓库唯一一份） | 对应 **callfans-admin** Job：`mvn package` → `docker build admin/` → 推 Harbor `172.25.1.220/callfans/callfans-admin` → SSH 到 172.25.1.214 执行 `install.sh / upgrade.sh / rollback.sh` | 已改造 |
| `docker-compose.yml`（根目录） | 本地开发全栈（含 local profile、build 源码），不是发版入口 | 不动 |
| `deploy/docker-compose.yml` | 离线制品包 compose，镜像 tag 用 `${VERSION}`，host 网络 | 仅作参考，不是服务器运行入口 |
| `deploy/install.sh` / `install.bat` | **离线制品包安装器**（`load-images/start/stop`） | 与服务器上的 `install.sh` 不是同一脚本，不能混用 |
| `deploy/services.yaml` | 离线包镜像清单，与当前“单 admin 镜像”实际不一致 | 历史遗留，本次不扩大范围 |
| `deploy/mysql/init/*.sql` | 全量初始化 SQL（01~08），只增不改 | 首次安装的 SQL 来源 |
| `db/*.sql` | 历史增量 SQL（5~29），未进制品包 | 仅作参考 |
| `制品管理规范.md` | 定义 semver、manifest、离线 tar.gz | 对外离线交付继续遵循；内部服务器发版用时间戳发布 ID |

### 1.2 目标服务器 172.25.1.214

- `ROOT_DIR=/home/callfans/callfans_standard`，`DATA_ROOT=/home/callfans/callfans-data`，数据目录已与产品目录分离。
- 活动配置文件实际文件名是 **`.env`**（不是 `env`），由 `install.sh` 生成，可手工调整。
- `.env` 当前 `VER=` 为空；`VER` 仅是“最近一次部署时间戳”的展示字段，真实版本以各 `*_IMAGE` 键为准。
- 自研镜像 tag 是手工时间戳：`callfans-admin:20261106_172340`、`callfans-platform:20260827_151102`、`callfans-rpa:202611061642`。
- 部分第三方镜像使用 `latest`：`scrcpy-live:latest`、`teddysun/xray:latest`、`xray-rest:latest`。
- `ROOT_DIR` 下已有 `admin/ auth/ core/ server/ backup/ config/ hyctl/ images/ .datadir` 以及三个脚本与 `docker-compose.yml`。
- `SCRCPY_IMAGE` 指向 Harbor，说明新服务器具备直接访问 `172.25.1.220` 并拉取镜像的条件（Harbor 已配置免登录）。

### 1.3 Job 与 Jenkinsfile 的对应关系

| Jenkins Job | 对应 Jenkinsfile | 结论 |
| --- | --- | --- |
| `callfans-admin` | 本仓库根目录 `Jenkinsfile` | 本次改造对象 |
| `callfans-platform` | `D:\workspace-open\callfans-platform\JenkinsFile`（大写 F），构建 `platform-management/`，镜像 `callfans-platform` | 本次改造对象 |
| `callfans-cloud-phone`、`new-admin` | 不在本次范围 | 不动 |

> 不存在“一份 Jenkinsfile 共用两个 Job”；两个服务各一份，本次只改这两份。

---

## 2. “产品目录”的解释

- **产品目录** = 服务器实例根目录 `ROOT_DIR=/home/callfans/callfans_standard`，承载“当前运行什么”的可执行资产：`.env`、`docker-compose.yml`、各服务目录、运维脚本、`images/`。
- 服务器脚本**不按版本复制产品目录**：`ROOT_DIR` 始终只有一份，由 `.env` 中各 `*_IMAGE` tag 表达“当前是什么版本”（`VER` 只是最近一次部署时间戳，不参与版本判定）。
- 版本可追溯性由 `DATA_ROOT/.callfans/versions.json` 与 `rollback/` 回滚点提供；运行数据始终在 `DATA_ROOT`，不随版本复制。

---

## 3. 方案选型

| 方案 | 做法 | 优点 | 缺点 | 结论 |
| --- | --- | --- | --- | --- |
| **A. 镜像 tag + 回滚点 + 版本台账**（服务器已实现） | 升级前冻结 `.env.before`、镜像 tag 清单、可选 DB dump；升级后把镜像 tag 写回 `.env` 并追加 `versions.json` | 改动小、可回滚、与现有脚本一致 | 不能回滚 compose/配置文件本身 | **采用** |
| B. `releases/<版本>` 目录 + `current` 软链（v0.2 设想） | 每版冻结 compose/env/conf 快照，切软链 | 配置也能回滚 | 服务器脚本尚未实现，需较大改造 | 不采用；如后续需要，作为增量增强 |
| C. 离线整包替换（现有《制品管理规范》） | 每次出整包 tar.gz 解压覆盖 | 离线友好 | 不可回滚、包大 | 保留为离线/客户现场交付方式 |

核心理由：以现有脚本实际行为为准，Jenkins 侧只做参数对齐与最小增补，避免为了“理想布局”重写已在生产使用的三个脚本。

---

## 4. 版本号与镜像 tag 策略

### 4.1 发布版本号 `RELEASE_ID`

- 格式：`YYYYMMDD_HHMMSS`（Asia/Shanghai），例如 `20261123_153000`。
- 作为各服务镜像的 tag（`ADMIN_IMAGE` / `PLATFORM_IMAGE` 等）；同时写入 `.env` 的 `VER`，但 `VER` 只是“最近一次部署时间戳”，仅用于展示与回滚点命名。
- 与现有 `callfans-admin:20261106_172340` 等时间戳口径一致，天然可排序。
- **不产生版本目录**；版本历史记录在 `DATA_ROOT/.callfans/versions.json` 的 `history` 数组（最新在前）。

### 4.2 镜像命名与标签

| 类型 | tag 规则 | 说明 |
| --- | --- | --- |
| 本次重建的自研镜像（admin / platform） | `<RELEASE_ID>` | 唯一标签，不可变 |
| 未重建的组件 | 保留 `.env` 中现有 tag | 只替换本服务镜像键，其余原样 |
| 第三方镜像 | 固定版本优先；`latest` 建议后续固定 | 回滚点的 `images.json` 记录升级前 tag |

- 推送 `<REGISTRY>/callfans/<image>:<RELEASE_ID>`，不再推送 `latest` / `dev`；
- 服务器上由 Jenkins **拉取并 retag 成短名** `callfans-admin:<RELEASE_ID>`、`callfans-platform:<RELEASE_ID>`，保持 `.env` 现有短名口径；
- 服务器脚本本身不做 `docker pull`，也不读写 Harbor 凭据。

---

## 5. 服务器实际目录布局

```
/home/callfans/callfans_standard/                 # ROOT_DIR（程序目录，单一）
├── .env                                          # 唯一活动配置：全部 *_IMAGE + 端口 + TZ/HOST_IP（VER=最近部署时间戳，仅展示）
├── .env.bak                                      # install.sh 生成新 .env 前的备份
├── .env.bak.<版本>                               # upgrade.sh 每次升级前的备份
├── .datadir                                      # 一行指针，指向 DATA_ROOT
├── docker-compose.yml
├── install.sh / upgrade.sh / rollback.sh
├── images/*.tar                                  # 离线镜像（install.sh 加载）
├── admin/ auth/ core/ server/ config/ backup/ hyctl/ nginx/ mysql/
└── .last-run.json                                # 数据目录未确定时的兜底结果文件

/home/callfans/callfans-data/                     # DATA_ROOT（数据目录）
├── .callfans/
│   ├── deploy.conf                               # 数据目录记录（install 写，rollback 读）
│   ├── versions.json                             # 版本台账：current + service_versions + history
│   ├── last-run.json                             # 最近一次脚本结果（CALLFANS_RESULT）
│   ├── applied/*.applied                         # 增量 SQL 已应用标记
│   └── rollback/
│       └── 20261123_153000__from-20261106_172340__to-20261123_153000/
│           ├── .env.before
│           ├── images.json                       # 升级前镜像 tag 清单
│           ├── meta.json                         # from / to / created_at
│           └── databases.sql                     # 仅未传 --skip-db 时生成
├── backup/<时间戳>/databases.sql                 # install --reset-db / rollback --backup
├── mysql/data mysql/logs redis/data minio/... rabbitmq/ nginx/logs server/*/logs
```

**没有** `releases/`、`current`、`previous`、`.deploy.lock`（锁需新增，见 §11.3）。

### 5.1 compose 调用方式

脚本内部统一在 `ROOT_DIR` 下执行 `docker compose up -d [--no-deps <服务>]`，依赖根目录 `docker-compose.yml` 与 `.env`。
因此**不要**在 Jenkins 侧改用 `-f`/`--project-directory`/`-p` 另一套调用，否则会与脚本的容器名/网络名不一致。

### 5.2 `versions.json` 结构（v0.5）

```json
{
  "current": "20261123_200814",
  "service_versions": {
    "ADMIN_IMAGE": "callfans-admin:20261123_200814",
    "PLATFORM_IMAGE": "callfans-platform:20260827_151102",
    "MYSQL_IMAGE": "mysql:8.0"
  },
  "updated_at": "2026-11-23 20:08:14",
  "history": [
    {
      "version": "20261123_200814",
      "deployment_id": "20261123_200814",
      "from": "20261123_195843",
      "applied_at": "2026-11-23 20:08:14",
      "rollback_point": ".../rollback/20261123_200814__from-20261123_195843__to-20261123_200814",
      "images": { "ADMIN_IMAGE": "callfans-admin:20261123_200814" },
      "service_versions": { "ADMIN_IMAGE": "...", "PLATFORM_IMAGE": "...", "MYSQL_IMAGE": "..." },
      "sql": []
    }
  ]
}
```

- `current` / `version` / `deployment_id` 都只是部署时间戳标识，**不用于新旧比较**；
- **版本以 `service_versions` 为准**：顶层是当前各服务镜像快照，每个历史条目也各自记录当时的 `service_versions`，因此 admin / platform 独立发版可分别追溯；
- 老台账（顶层无 `service_versions`）在下次升级时自动补写顶层字段，既有历史条目不改写。

---

## 6. `.env` 口径与合并规则

### 6.1 保持不变的约定

- 文件名 `.env`，`KEY=VALUE`，注释风格保持。
- `VER` 每次部署写为本次部署时间戳（`--version`，留空自动生成），语义固定为“最近一次部署时间戳”，仅供展示/回滚点命名；任何分支都不得用它判定版本。
- 端口、`TZ`、`ROOT_DIR`、`DATA_ROOT`、`HOST_IP`、`NETWORK_MODE` 由人维护。

### 6.2 升级时的实际合并算法（`upgrade.sh`）

1. 读取 `ROOT_DIR/.env`；
2. 仅替换 **manifest 白名单键**（或 `--admin-image/--platform-image` 注入键）对应的 `*_IMAGE`；`VER` 在合并后单独改写为本次部署时间戳（不参与版本判定）；
3. 其余行原样保留（端口、`TZ`、`ROOT_DIR`、`DATA_ROOT`、`HOST_IP`、`NETWORK_MODE` 不会被覆盖）；
4. 白名单键在 `.env` 中不存在时追加到末尾；
5. 写前 `cp .env .env.bak.<目标版本>`，再整体替换。

**manifest 禁止修改** `DATA_ROOT / ROOT_DIR / TZ / HOST_IP`，脚本会直接报错退出；同一键不能同时出现在 `images` 与 `env` 中。

> 与 v0.2 的差异：不是“版本快照覆盖 release-owned 键”，而是“白名单按需替换、其余原样保留”。结果等价，但实现以白名单为准。

---

## 7. 首次安装 / 纳入版本管理

### 7.1 全新服务器（无 `.env`、无 `.datadir`）

```bash
cd /home/callfans/callfans_standard
./install.sh -y --host-ip 172.25.1.214 \
             --version <RELEASE_ID> \
             --admin-image callfans-admin:<RELEASE_ID>
```

- 镜像来源：`images/*.tar`（`docker load`）；如需跳过加载加 `--skip-images`。
- 数据库：`DATA_ROOT` 中库不存在时执行 `mysql/init/*.sql`；已存在则跳过，并执行 `mysql/upgrade/*.sql` 中未应用的增量。
- 生成 `.env`（`VER=<RELEASE_ID>`、各 `*_IMAGE`）、创建网络、`docker compose up -d`。
- 初始化 `DATA_ROOT/.callfans/versions.json`（`kind=install`）。
- 退出码：`0` 成功；`1` 失败（可直接重跑，已完成步骤自动跳过）。

### 7.2 已运行但尚未纳入版本管理（无 `.datadir` / 无 `.env`）

```bash
./install.sh -y --skip-images --skip-db --host-ip 172.25.1.214 \
             --version <RELEASE_ID> \
             --admin-image callfans-admin:<RELEASE_ID>
```

- `--skip-images`：沿用本地镜像；
- `--skip-db`：不动数据库（现有库已初始化）；
- 作用是把现场纳入版本管理，写入各 `*_IMAGE`、`.env` 与 `versions.json`（`VER` 仅记录本次部署时间戳）。
- Jenkins 的 `deploy` 在检测到缺少 `.datadir` 或 `.env` 时自动走这条路径（不再看 `VER`）。

### 7.3 待脚本增补

`install.sh` 已按 §11.3 增补 `--version / --admin-image / --platform-image`（`outputs` 模板已实现，替换到服务器后生效）。

---

## 8. 升级流程

### 8.1 Jenkins 实际调用（脚本增补后）

```bash
cd /home/callfans/callfans_standard
./upgrade.sh --version <RELEASE_ID> \
             --admin-image callfans-admin:<RELEASE_ID> \
             --skip-db -y --retention 3
```

platform Job 把 `--admin-image` 换成 `--platform-image`。

- `--skip-db`：跳过增量 SQL 与 DB dump。本链路只换镜像，不做库变更，因此回滚点不含 `databases.sql`，符合“不做 DB 备份留存”。
- `--retention 3`：成功后裁剪回滚点与 `.env.bak.*`，并清理超出保留数的 callfans 自有镜像标签（第三方镜像不动，被容器占用的跳过）。

### 8.2 `upgrade.sh` 内部实际步骤

1. 预检：Docker/compose、`.datadir`、`.env` 就绪；`--version` 只做格式校验（`YYYYMMDD_HHMMSS`），为空自动生成。**不做 VER 比对，不做新旧/降级拦截**；“是否已是目标版本”改为按本次变更的 `*_IMAGE` 键与 `.env` 现值逐个比对（按镜像名归一化，`registry/callfans/x:tag` 与 `x:tag` 视为同一镜像），全部一致且无增量 SQL 时打印“目标镜像/配置与当前 .env 一致，无需升级。”并退出 0。
2. 留回滚点：`DATA_ROOT/.callfans/rollback/<TS>__from-<旧>__to-<新>/` 写入 `.env.before`、`images.json`、`meta.json`；未传 `--skip-db` 时再写 `databases.sql`。
3. 应用：加载镜像（或 Jenkins 已拉取）→ 白名单更新 `.env` → 执行增量 SQL（`.applied` 去重）→ `docker compose up -d --no-deps <受影响服务>`。
4. 验证：按本次实际变更的 `*_IMAGE` 键逐个校验——`.env` 中该键等于目标镜像引用（允许全名/短名等价），且对应容器以该镜像运行；任一不符即自动回退。**没有 HTTP 健康闸门，也不再拿 `VER` 做校验**。
5. 记录：追加 `versions.json` 的 `history`，更新 `current`。
6. 失败：自动恢复 `.env` 并重建受影响服务，数据库默认不恢复；按失败阶段返回 `1`（已回退）或 `3`（回退失败需人工）。

### 8.3 脚本原生升级包方式（保留）

```bash
./upgrade.sh --package upgrade-<版本> -y
```

升级包需含 `manifest.json`、`images/*.tar`、`mysql/upgrade/*.sql`。此方式适合整包交付；Jenkins 单服务发版走 §8.1，不生成升级包。

---

## 9. 回滚流程

```bash
./rollback.sh --list                    # 列回滚点（新 -> 旧）与当前版本
./rollback.sh -y                        # 回退到最近一次升级前（默认不动数据库）
./rollback.sh --point <回滚点目录> -y    # 指定回滚点
./rollback.sh --dry-run                 # 只打印将执行的动作
./rollback.sh --point <目录> --restore-db --force-restore-db   # 连库恢复（高危）
```

- **默认语义**：只恢复 `.env`（含各 `*_IMAGE`；`VER` 随 `.env` 一并回退，仅作展示），再 `docker compose up -d` 重启全部服务；数据库不动。
- 连库恢复会覆盖 5 个业务库（`callfans_job / callfans-standard / plat_form / rpa / gy_gateway`），并清空 `.callfans/applied/*.applied`，下次安装会重新评估增量 SQL。
- 回滚点不删除；清理由 `upgrade.sh --retention` 执行（同时清理超出保留数的 callfans 自有镜像标签）。
- 退出码：`0` 成功；`2` 参数/前置条件失败（现场未改）；`3` 回滚中断（`.env` 已另存为 `.env.rollback.<时间戳>`）。

> Jenkins 参数从 `ROLLBACK_TO` 改为 `ROLLBACK_POINT`：填回滚点目录名/路径；留空即“最近一次升级前”。

---

## 10. 版本保留与清理

| 对象 | 脚本现状 | 本方案要求 |
| --- | --- | --- |
| 版本目录 | 不存在 | — |
| 版本台账 `versions.json` | 只增不减 | 保留全部历史条目（文件很小） |
| 回滚点 | 不自动删 | `--retention 3`：成功后保留最近 3 个回滚点，删除更早的回滚点及对应 `.env.bak.<版本>` |
| `.env.bak.*` | 每次升级新增 | 随回滚点一起裁剪到最近 3 个 |
| 镜像 | 不自动删 | `--retention 3` 同时清理超出保留数的 callfans 自有镜像标签（全名+短名都覆盖）；第三方镜像、被任何容器（含已停止）占用的镜像跳过；只删标签，image id 仅在无标签且无占用时删除 |
| 数据库备份 | 升级默认 dump 到回滚点 | Jenkins 链路传 `--skip-db`，不产生 dump；不做留存 |

清理只在升级成功后执行；失败升级不触发清理。

镜像清理规则（`upgrade.sh` 的 `cleanup_old_images`）：

- **只处理自有镜像**：镜像仓库名（去掉 registry 前缀与 tag）匹配 `callfans` 或 `callfans-*`；`mysql / redis / nginx / minio / tdengine / rabbitmq / xxl-job / xray / scrcpy` 等第三方镜像一律不碰。
- **保留集合**：最近 `--retention` 个 `history` 版本引用的 `*_IMAGE` + 当前 `.env` 中所有 `*_IMAGE` + 仍保留的回滚点里的 `images.json`；只有超出该集合的旧版本标签才是候选。
- **占用判断**：`docker ps -a --format '{{.Image}}'` 与 `docker ps -aq | docker inspect` 双路汇总镜像 id；被任何容器（含已停止）使用的标签打印 `[跳过] ...：仍被容器使用（含已停止容器）`。
- **只删标签**：`docker rmi <repo:tag>`；删完后用 `docker image inspect --format '{{len .RepoTags}}'` 确认该 image id 已无任何标签且无容器占用，才删除该 image id。
- **dry-run**：只打印 `[信息] [dry-run] 将删除镜像标签: ...`，不执行任何 `rmi`。
- `CALLFANS_RESULT` 增加 `image_cleanup: {"deleted": n, "skipped": n}`，既有字段不变。

---

## 11. Jenkinsfile 改造

### 11.1 callfans-admin（本仓库根 `Jenkinsfile`）

参数（仅保留 5 个）：

| 参数 | 说明 |
| --- | --- |
| `GIT_REPO` / `DEPLOY_BRANCH` | 仓库来源与分支/标签选择 |
| `ACTION` | `deploy` / `build` / `rollback` |
| `VERSION` | 留空自动生成 `YYYYMMDD_HHMMSS`；作为本次镜像 tag 与 `.env` 的 `VER`（`VER` 仅为部署时间戳，不做版本判定） |
| `ROLLBACK_POINT` | `ACTION=rollback` 时可选；留空=最近一次升级前 |

固定常量（写在 `environment` 块，不作为参数暴露）：`SSH_CONFIG=callfans-prod`、`HOST_IP=172.25.1.214`、`REGISTRY=172.25.1.220/callfans`、`REMOTE_DIR=/home/callfans/callfans_standard`。

阶段：

| 阶段 | 动作 |
| --- | --- |
| Checkout | 保留双仓库选择与分支校验；计算 `RELEASE_ID`、`FINAL_TAG`、`IMAGE_REF` |
| Build | `mvn clean package -DskipTests` |
| Docker Build | 只打 `<IMAGE_NAME>:<RELEASE_ID>` 与 `<REGISTRY>/<IMAGE_NAME>:<RELEASE_ID>`，不再打 `latest`/`dev` |
| Docker Push | 只推 `<REGISTRY>/<IMAGE_NAME>:<RELEASE_ID>` |
| Deploy | 服务器预检 → `docker pull` + retag 短名 → 无 `.datadir`/`.env` 或 `.env` 中 `ADMIN_IMAGE` 为空时走 `install.sh`，否则 `upgrade.sh`（全程按镜像键比对，不读 `VER`）；`ACTION=rollback` 走 `rollback.sh` |
| Verify | 无 `when`；`ACTION=deploy` 时校验 `.env` 的 `ADMIN_IMAGE` 等于目标镜像引用（短名/全名等价）、且对应容器以该镜像运行；HTTP 健康检查仅告警 |
| Cleanup | 删除 Jenkins 本地临时镜像 |
| Rollback | `ACTION=rollback`：`rollback.sh --list` → `--point`/默认 → `-y` |

prod 部署命令（已写入 Jenkinsfile）：

```bash
# 预检（Jenkins 执行）
docker pull <IMAGE_REF> && docker tag <IMAGE_REF> callfans-admin:<RELEASE_ID>

# 首次（无 .datadir/.env）
./install.sh -y --skip-images --skip-db --host-ip 172.25.1.214 \
             --version <RELEASE_ID> --admin-image callfans-admin:<RELEASE_ID>
# 已有部署（按 ADMIN_IMAGE 判断）
./upgrade.sh --version <RELEASE_ID> --admin-image callfans-admin:<RELEASE_ID> \
             --skip-db -y --retention 3
```

### 11.2 callfans-platform（独立仓库 `JenkinsFile`）

- 构建产物 `platform-management/target/callfans-platform.jar`，镜像 `callfans-platform`，推送凭据 `harbor-credentials-LQ`。
- 参数仅 `DEPLOY_BRANCH`、`ACTION`、`VERSION`、`ROLLBACK_POINT`（仓库地址硬编码在 Checkout）；固定常量与 admin 相同，仅镜像键改为 `--platform-image`。
- platform 无 actuator：Verify 只校验 `.env` 的 `PLATFORM_IMAGE` 等于目标镜像、且对应容器以该镜像运行；宿主 `8899`/`/platform/` 探测仅告警。
- 两个 Job 各自发布时，都只替换自己那一项镜像键，其余组件沿用 `.env` 现值；因此任一时刻 `.env` 是一份完整可运行配置。

### 11.3 服务器脚本接口：已核对现状 + 需增补项

#### A. 已核对的实际接口

| 项 | `install.sh` | `upgrade.sh` | `rollback.sh` |
| --- | --- | --- | --- |
| 入参 | `--tz --host-ip --data-dir --force-data-dir --adopt-data --no-adopt-data --reset-db --skip-db --skip-images --version --admin-image --platform-image -y/--yes -h` | `--package <目录> --data-dir --skip-images --skip-db --version --admin-image --platform-image --retention --dry-run -y/--yes -h` | `--list --backup --point <目录> --restore-db --force-restore-db --data-dir --dry-run -y/--yes -h` |
| 版本来源 | 各 `*_IMAGE`（`VER` 仅记录本次部署时间戳） | 镜像键由 CLI/manifest 指定；`--version`/manifest `version` 仅作部署标识 | 回滚点 `meta.json` 的 `from/to`（部署标识） |
| 工作目录 | 脚本所在目录 = `ROOT_DIR` | 同左 | 同左 |
| 数据目录 | `.datadir` → `DATA_ROOT/.callfans/deploy.conf` → `CALLFANS_DATA_ROOT` | 同左 | 同左 |
| `.env` 写入 | 全量重生成（保留端口等主机值），先备份 `.env.bak` | 只改白名单键，先备份 `.env.bak.<版本>` | 用 `.env.before` 覆盖，当前 `.env` 另存 `.env.rollback.<时间戳>` |
| 回滚点 | 无 | `DATA_ROOT/.callfans/rollback/<TS>__from-<旧>__to-<新>/` | 读取上述目录 |
| 版本台账 | 首次初始化 `versions.json`（含 `service_versions`） | 追加 `history`、更新 `current` 与顶层 `service_versions` | 成功后更新 `current` |
| 退出码 | `0 / 1`（`3` 为需人工，当前路径未触发） | `0 / 1 已自动回退 / 2 前置失败 / 3 回退失败` | `0 / 2 前置失败 / 3 中断` |
| 机器可读 | `CALLFANS_RESULT {json}` + `.callfans/last-run.json` | 同左 | 同左 |
| 日志前缀 | `[步骤 x/9] [错误] [警告] [信息] [跳过] [失败]` | `[步骤 x/5] [OK] [错误] [警告] [跳过] [失败]` | `[步骤 x/3] [错误] [警告]` |
| 并发锁 | 无 | 无 | 无 |
| 自动清理 | 无 | `--retention` 裁剪回滚点/`.env.bak.*`，并清理超出保留数的 callfans 自有镜像标签（跳过容器占用） | 无 |
| HTTP 健康检查 | 无（只数容器数量） | 无（只查容器 Running + 各 `*_IMAGE` 与运行镜像一致） | 无（只重启） |

#### B. 需增补项（已在 `outputs` 模板落地，待替换到服务器）

**`install.sh`**

| # | 位置 | 改什么 |
| --- | --- | --- |
| 1 | 参数解析 `while`（约 L89–113） | 新增 `--version <ID>`、`--admin-image <ref>`、`--platform-image <ref>` 三个分支 |
| 2 | 变量声明（约 L36–44） | 新增 `VER=""`、`ADMIN_IMAGE_CLI=""`、`PLATFORM_IMAGE_CLI=""` |
| 3 | `usage()`（约 L46–87） | 补三行说明 |
| 4 | 步骤 4 镜像加载结束后、调用 `generate_env` 前（约 L803 / L846） | 用 CLI 值覆盖 `ADMIN_IMAGE_TAG` / `PLATFORM_IMAGE_TAG`；`VER` 仅取 `--version` 或自动生成时间戳（不再从镜像 tag 推导） |
| 5 | 收尾（约 L1048 前） | 可选：按 `--retention 3` 裁剪 `.env.bak.*`；不传则不动 |

**`upgrade.sh`**

| # | 位置 | 改什么 |
| --- | --- | --- |
| 1 | 变量声明 / 参数解析（约 L41–52、L100–118） | 新增 `--version <ID>`、`--admin-image <ref>`、`--platform-image <ref>`、`--retention <n>` |
| 2 | 预检（约 L496–520） | `--package` 仅在“没有 CLI 镜像参数”时必填；有 CLI 镜像时跳过 manifest 必需性 |
| 3 | manifest 解析后（约 L570–580） | `--version` 非空时覆盖 `TGT_VER`（仅作部署标识）；为空自动生成时间戳；不再做新旧比较 |
| 4 | 镜像预检（约 L610–642） | CLI 注入项不参与 tar 校验；`MAN_IMG_*` 仍只来自 manifest；去掉 `VER` 可读门禁 |
| 5 | 变更清单（约 L668–684） | 把 CLI 镜像追加进 `CHANGE_KEYS / CHANGE_MAP / OLD_TAG`；“已是最新”改为逐 `*_IMAGE` 键与 `.env` 比较 |
| 6 | 回滚点 `images.json`（约 L725–737）、`versions.json` 的 `images`（约 L881–888） | 循环改为“manifest 镜像 + CLI 镜像”的并集；台账增加 `deployment_id` 与 `service_versions` |
| 7 | 镜像加载（约 L769–782） | 保持只遍历 manifest 镜像；CLI 镜像由 Jenkins 预拉取 |
| 8 | 成功收尾（约 L901–914） | 按 `--retention`（默认 3）裁剪回滚点与 `.env.bak.*`，并清理超出保留数的 callfans 自有镜像标签（dry-run 只打印） |
| 9 | 脚本开头（L34 `cd "$CURRENT_DIR"` 后） | 新增 `flock -n` 锁（见下），冲突返回 `2` |

**`rollback.sh`**

| # | 位置 | 改什么 |
| --- | --- | --- |
| 1 | 无必改 | Jenkins 已改用 `--list` + `--point`/默认 + `-y` |
| 2 | 可选：`list_points()`（约 L213–224） | 输出每行附带 `meta.json` 的 `from -> to`，方便人工挑选 |

**三个脚本共同建议**

| 项 | 做法 |
| --- | --- |
| 并发锁 | 在 `DATA_ROOT/.callfans/` 下加 `deploy.lock`：`exec 9>"$DATA_ROOT/.callfans/deploy.lock"; flock -n 9 || { echo "[错误] 已有发版进行中"; exit 2; }`。`install`/`upgrade`/`rollback` 一致，避免两个 Job 同时改 `.env` |
| 保留 3 个 | 只在 `upgrade.sh` 成功后执行，按回滚点目录名时间戳倒序保留 3 个，连带清理对应 `.env.bak.<版本>`；同时清理超出保留数的 callfans 自有镜像标签（仅标签，第三方与容器占用跳过） |
| 返回码 | 沿用现有口径，不新增码；锁冲突复用 `2`（upgrade/rollback）或 `1`（install） |

---

## 12. 文件清单

| 文件 | 动作 | 说明 |
| --- | --- | --- |
| `Jenkinsfile` | 已修改 | admin：参数、tag、推送、prod 部署/回滚/校验按脚本实际接口 |
| `D:\workspace-open\callfans-platform\JenkinsFile` | 已修改 | platform：同上，镜像键用 `--platform-image` |
| 服务器 `install.sh` | 待替换 | `outputs` 模板已按 §11.3 B 增补 `--version / --admin-image / --platform-image` |
| 服务器 `upgrade.sh` | 待替换 | `outputs` 模板已增补 CLI 镜像、`--retention`（含镜像标签清理）、逐镜像键校验 |
| 服务器 `rollback.sh` | 不改（可选增强） | Jenkins 已按 `--point` 调用 |
| 服务器 `docker-compose.yml` | 待核对 | **原文未提供**；需确认项目名、网络、挂载与 `.env` 变量引用 |
| `deploy/docker-compose.yml` | 本次未改 | 离线制品包 compose |
| `制品管理规范.md` | 本次未改 | 后续补充“内部时间戳发布 ID”与 semver 的关系 |
| `发版升级方案-docker-compose.md` | 已更新 | 本文档 v0.5 |

---

## 13. 上线操作步骤（172.25.1.214）

### 13.1 部署前置：Harbor 为 HTTP 明文（一次性环境配置）

Harbor 部署在 `http://172.25.1.220`，未配置 TLS 证书，`https://172.25.1.220/v2/` 不可访问；镜像仓库地址固定为 `172.25.1.220/callfans`。

因此，**构建机（Jenkins agent）与目标服务器 172.25.1.214 的 Docker daemon 都必须把 `172.25.1.220` 加入 `insecure-registries`**，然后重启 Docker：

```json
// /etc/docker/daemon.json
{
  "insecure-registries": ["172.25.1.220"]
}
```

```bash
sudo systemctl restart docker
```

验证（两台机器都要执行，输出中应包含 `172.25.1.220`）：

```bash
docker info | grep -A3 'Insecure Registries'
```

- 这是**环境一次性配置**，不在 Jenkinsfile / install.sh / upgrade.sh 里做；流水线不会修改 `daemon.json`，也不会重启 Docker。
- 流水线不访问 `https://172.25.1.220/v2/` 等 registry API，也不做 curl/manifest 探测；镜像拉取、推送、校验全部走 Docker daemon（`docker pull` / `docker push` / `docker image inspect`）。
- 未配置时的典型报错：`http: server gave HTTP response to HTTPS client` 或 `x509: certificate signed by unknown authority`。此时先按本节修正，不要改流水线。

### 13.2 上线步骤

1. 确认 Docker / Compose v2、`callfans` 用户在 `docker` 组、`ROOT_DIR` 可写。
2. 按 §13.1 完成两台机器的 `insecure-registries` 配置并验证；确认服务器可直接 `docker pull 172.25.1.220/...`（Harbor 已配置免登录，Jenkins 部署阶段不做任何 registry 登录）。
3. 备份现有 `.env`、`docker-compose.yml`（脚本也会自动备份）。
4. 把改好的 `install.sh / upgrade.sh` 放入 `ROOT_DIR`，原文件保留为 `.bak`（`rollback.sh` 无需替换）。
5. 触发 `callfans-admin` 的 `ACTION=deploy`：
   - 缺少 `.datadir`/`.env`，或 `.env` 中 `ADMIN_IMAGE` 为空 → 走 `install.sh --skip-images --skip-db` 纳入版本管理；
   - 之后再次 deploy → 走 `upgrade.sh`（按 `ADMIN_IMAGE` 判断是否已有部署，不读 `VER`）。
6. 校验：
   - `grep '^ADMIN_IMAGE=' .env` 等于 `callfans-admin:<本次 RELEASE_ID>`（`VER` 仅供展示，可不校验）；
   - `grep -E '^(ADMIN_IMAGE|PLATFORM_IMAGE)=' .env` 指向新 tag；
   - `docker compose ps` 中 `callfans-admin` 为 Running，且 `docker inspect -f '{{.Config.Image}}'` 为该 tag；
   - `cat /home/callfans/callfans-data/.callfans/versions.json` 的 `current` 已更新，`service_versions` 中 `ADMIN_IMAGE` 为本 tag；
   - `./rollback.sh --list` 能看到本次升级产生的回滚点。
7. 触发 `callfans-platform` 的 `ACTION=deploy`，确认只替换 `PLATFORM_IMAGE`，`ADMIN_IMAGE` 不变。
8. 触发一次 `ACTION=rollback`（`ROLLBACK_POINT` 留空），确认 `.env` 恢复上一版 tag 且数据库未变；再重新 deploy 回到新版本。

---

## 14. 测试方案与观察指标

### 14.1 测试场景

| # | 场景 | 操作 | 预期 |
| --- | --- | --- | --- |
| T1 | 首次纳入版本管理 | `install.sh -y --skip-images --skip-db --version <ID> --admin-image <ref>` | `.env` 的各 `*_IMAGE` 写入指定 tag，`versions.json` 初始化（含 `service_versions`），容器重建；`VER` 为部署时间戳 |
| T2 | 正常升级 | Jenkins `ACTION=deploy` | 回滚点生成，只重建 admin 且 `ADMIN_IMAGE` 更新，`PLATFORM_IMAGE` 与其余容器不动 |
| T3 | 重复版本 | 用与 `.env` 相同的 `ADMIN_IMAGE` 再 deploy | `upgrade.sh` 判定“目标镜像/配置与当前 .env 一致”，退出 0，现场不变 |
| T4 | 升级失败自动回退 | 推一个启动即退出的镜像 | 服务未 Running → 自动恢复 `.env` 与旧 tag，返回 1 |
| T5 | 手动回滚 | `rollback.sh -y` 或 `--point <目录> -y` | `.env` 恢复，服务重启，数据库未变 |
| T6 | 主机级配置保留 | 改 `.env` 的 `ADMIN_PORT` 后升级/回滚 | 端口保留（不在白名单内） |
| T7 | 并发升级 | 两个 Job 同时触发 | 后到者因 `flock` 退出 2（需先加锁） |
| T8 | 离线镜像 | 断网，`install.sh` 加载 `images/*.tar` | 加载成功并可启动 |
| T9 | 保留 3 个 | 连续升级 4 次 | 只剩最近 3 个回滚点与对应 `.env.bak.*` |
| T10 | 连库回滚 | `rollback.sh --point <目录> --restore-db --force-restore-db` | 5 个业务库被覆盖，`.applied` 清空 |

### 14.2 观察指标

| 指标 | 目标 |
| --- | --- |
| 升级总耗时 | ≤ 5 分钟（不含镜像拉取） |
| 业务中断时长 | ≤ 90 秒（单实例 admin 重启） |
| 自动回退耗时 | ≤ 120 秒 |
| 回滚点数量 | ≤ 3（`--retention 3` 生效后） |
| 磁盘水位 | 升级前 ≥ 10GB；低于 5GB 告警 |

### 14.3 日志与结果关键字

- 脚本原生：`[步骤 1/5] 预检`、`✓ 预检通过`、`[错误]`、`[警告]`、`升级完成: <旧> -> <新>`
- 机器可读：`CALLFANS_RESULT {"script":"upgrade",...}`；结果文件 `DATA_ROOT/.callfans/last-run.json`
- Jenkins 侧：`[precheck]`、`[deploy]`、`[verify]`、`[rollback]`

### 14.4 运行态观察命令

```bash
cd /home/callfans/callfans_standard
grep -E '^(VER|ADMIN_IMAGE|PLATFORM_IMAGE)=' .env
cat /home/callfans/callfans-data/.callfans/versions.json
ls -1dt /home/callfans/callfans-data/.callfans/rollback/*/ | head
cat /home/callfans/callfans-data/.callfans/last-run.json
docker compose ps
docker inspect --format '{{.Name}} {{.State.Status}} {{.RestartCount}}' callfans-admin
```

### 14.5 回归检查清单

- [ ] 登录、设备列表、任务下发、RPA 回调四条主链路可用
- [ ] `ADMIN_PORT`、`ADMIN_DEBUG_PORT` 与 nginx/RPA 配置一致
- [ ] 云机 ADB 隧道端口段未被破坏
- [ ] platform / rpa / scrcpy / xray 容器未因 `.env` 合并被重建
- [ ] MySQL / MinIO / TDengine / RabbitMQ 数据未受影响
- [ ] `versions.json` 的顶层 `service_versions`、`.env` 的各 `*_IMAGE`、容器实际运行镜像三者一致（`VER` 只表示最近部署时间戳）
- [ ] Jenkins 构建记录中 `releaseId`、`imageDigest` 可追溯

---

## 15. 仍需确认

1. **服务器 `docker-compose.yml` 原文**：需确认项目名、网络名、`callfans-admin`/`callfans-platform` 服务名与 `.env` 变量引用。Jenkins 校验里用的是容器名 `callfans-admin` / `callfans-platform`，若 compose 里名称不同需同步调整。
2. **Harbor 拉取与 HTTP 明文**：Harbor 为 `http://172.25.1.220`（无 TLS），构建机与 172.25.1.214 的 Docker daemon 都必须配置 `insecure-registries`（见 §13.1）；Harbor 已配置免登录，服务器无需 `docker login`（Jenkins 侧仅在 push 阶段沿用既有凭据，未新增认证步骤）。
3. **admin 健康端点**：脚本本身不做 HTTP 检查；Jenkins 的 `/actuator/health` 仅告警。若确认 admin 无 actuator，可删除该行。
4. **脚本增补落地**：§11.3 B 的改动已在 `2026-11-23/jenkins-compose-release/outputs/` 的 `install.sh` / `upgrade.sh` 模板中实现并通过 `bash -n`，替换到服务器后 Jenkinsfile 即可按现参数跑通。

已确认、不再作为待决策项：时间戳版本号、回滚只回代码/配置、只保留 3 个版本、不做 DB 备份留存、admin 端口 8080、SSH 凭据已具备、platform 仓库位置。

---

## 16. 主要风险

| 风险 | 影响 | 缓解 |
| --- | --- | --- |
| 脚本尚未增补 CLI 镜像参数 | Jenkins `deploy` 会因“未知参数”退出 1 | 先按 §11.3 B 落地脚本改动，再切换 Job |
| 无并发锁 | 两个 Job 同时写 `.env`，可能互相覆盖 | 增加 `flock`；Jenkins 侧避免同时触发 |
| `.env` 为单一活动配置 | 升级失败但自动回退失败时现场不一致 | 依赖 `.env.bak.<版本>` 与回滚点人工恢复；返回码 3 时人工介入 |
| 第三方 `latest` 漂移 | 回滚时镜像内容已变 | 回滚点 `images.json` 记录 tag；建议改固定版本 |
| 数据库前向迁移不可逆 | 回滚后旧代码遇到新表结构 | SQL 必须向后兼容；默认不自动回库 |
| 磁盘不足 | 镜像与回滚点写满 | 升级前水位检查；`--retention` 自动裁剪回滚点与超出保留数的自有镜像标签 |
