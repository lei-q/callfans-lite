# 服务器脚本增补说明（install.sh / upgrade.sh）

> 生成日期：2026-11-23
> 基线：服务器 172.25.1.214 上的 `install.sh`、`upgrade.sh`、`rollback.sh` 原文（用户提供的只读副本）
> 产物：`outputs/install.sh`、`outputs/upgrade.sh`
> 结论：`rollback.sh` 无需改动，本次不产出改版；Jenkins 已改用 `--list` + `--point`/默认 + `-y` 调用。

## 1. 改动原则

- 两个模板都是“原文逐字复制 + 最小增补”，没有重写流程、没有改步骤编号、没有改中文提示风格。
- 保留：`[步骤 x/N]`、`[错误]`、`[警告]`、`[信息]`、`[跳过]`、`[失败]`、`CALLFANS_RESULT {json}`、退出码语义。
- 所有新增代码都带 `# [CHANGE]` 注释，便于和原文对照审阅。
- 已通过 `bash -n` 语法检查；新参数的非法值校验已实测返回 1。

## 2. 文件与审阅方式

| 文件 | 说明 |
| --- | --- |
| `outputs/install.sh` | 原 `install.sh` + 3 个新参数 + `VER` 语义调整 + 台账 `service_versions` |
| `outputs/upgrade.sh` | 原 `upgrade.sh` + 4 个新参数、并发锁、回滚点与镜像标签清理、逐镜像键校验、台账 `service_versions` |
| `outputs/rollback.sh` | **未生成**：现有参数已满足 Jenkins 调用，不需要改 |

建议审阅方式：

```bash
# 在服务器或本地 Git Bash 中，与原文逐行对照；只看新增行
grep -n '\[CHANGE\]' outputs/install.sh outputs/upgrade.sh
bash -n outputs/install.sh
bash -n outputs/upgrade.sh
```

## 3. install.sh 改动清单

| # | 位置 | 改动 |
| --- | --- | --- |
| 1 | 文件头用法注释 | 增加 `--version`、`--admin-image`、`--platform-image` 三行 |
| 2 | `usage()` 的“选项”段 | 同上，补充格式与用途说明 |
| 3 | 参数变量区（`ASSUME_YES=0` 之后） | 新增 `VER_ARG`、`ADMIN_IMAGE_CLI`、`PLATFORM_IMAGE_CLI` |
| 4 | `while ... case` 参数解析 | 新增 3 个分支，缺值时 `[错误]` + `exit 1`（与其他参数一致） |
| 5 | 步骤 6「生成 .env」调用 `generate_env` 之前 | 用 CLI 值覆盖 `ADMIN_IMAGE_TAG`、`PLATFORM_IMAGE_TAG`；`VER` 仅取 `--version` 或自动生成时间戳 |
| 6 | `generate_env()` 的 `VER` 取值 | 改为 `${VER:-$(TZ=Asia/Shanghai date +%Y%m%d_%H%M%S)}`，不再从 `ADMIN_IMAGE` tag 推导 |
| 7 | 首次台账初始化 | entry 增加 `deployment_id` 与 `service_versions`；`images` 填同一份逐服务快照 |

关键点：

- `generate_env` 内部使用 `${VER:-$(TZ=Asia/Shanghai date +%Y%m%d_%H%M%S)}`、`${ADMIN_IMAGE_TAG:-...}`：`VER` 只作“最近一次部署时间戳”，不再从 `ADMIN_IMAGE` 的 tag 推导；镜像 tag 仍可在调用前放入同名全局变量覆盖。
- 注入位置在步骤 4「加载镜像」之后，优先级高于 `images/*.tar` 识别出来的 tag。
- 首次台账初始化同时写 `deployment_id` 与 `service_versions`（逐服务镜像快照）。
- 不传新参数时行为与原文一致，唯一差别是 `VER` 从“由镜像 tag 推导”改为“部署时间戳”。

## 4. upgrade.sh 改动清单

| # | 位置 | 改动 |
| --- | --- | --- |
| 1 | 文件头用法注释 | 增加 4 个新参数 |
| 2 | `usage()` 的“选项”段 | 同上 |
| 3 | 变量区 | 新增 `TGT_VER_CLI`、`ADMIN_IMAGE_CLI`、`PLATFORM_IMAGE_CLI`、`RETENTION=3`；`MANIFEST` 初始化为空 |
| 4 | 参数解析 | 新增 `--version`、`--admin-image`、`--platform-image`、`--retention` |
| 5 | 参数解析之后 | 版本格式 `YYYYMMDD_HHMMSS` 校验；`--retention` 必须为正整数 |
| 6 | `trap on_exit EXIT` 之后 | 新增 `flock -n` 并发锁，冲突时 `exit 2`（走“前置条件失败”，现场不改） |
| 7 | `on_exit()` | 新增 `flock -u 9` 显式释放锁（FD 关闭也会释放，双保险） |
| 8 | 步骤 1 预检：升级包定位 | 有 CLI 镜像时 `--package` 可选；仅当提供了 `PKG_DIR` 才检查目录与 `manifest.json` |
| 9 | manifest 解析 | 无 manifest 时跳过循环；`--version` 覆盖 manifest 的 `version` |
| 10 | 变更清单构建之后 | CLI 镜像并入 `CHANGE_KEYS / CHANGE_MAP / OLD_TAG`；新增 `ALL_IMG_KEY / ALL_IMG_TAG` |
| 11 | 回滚点 `images.json` | 改为遍历 `ALL_IMG_KEY`（manifest + CLI） |
| 12 | 受影响服务计算 | 改为遍历 `ALL_IMG_KEY`，保证 CLI 镜像对应服务会重建 |
| 13 | `versions.json` 的 `images` | 改为遍历 `ALL_IMG_KEY`，台账记录完整 |
| 14 | 步骤 5 收尾 | 新增 `cleanup_old_points()`：按 `--retention` 删除超出的回滚点及对应 `.env.bak.<版本>` |
| 15 | dry-run 计划输出 | 镜像数量口径改为 `ALL_IMG_KEY`；增加“清理超出保留数的旧镜像标签（dry-run 只打印）” |
| 16 | `cleanup_old_images()`（新增） | 按 `--retention` 清理超出保留数的 callfans 自有镜像标签：全名（含 registry）与短名都覆盖；第三方镜像一律跳过；被任何容器（含已停止）占用的跳过并打印 `[跳过]` 原因；只删标签，image id 仅在无标签且无占用时删除 |
| 17 | `emit_result()` | `CALLFANS_RESULT` 增加 `image_cleanup: {"deleted": n, "skipped": n}`，既有字段不变 |
| 18 | `CUR_VER` / `TGT_VER` / 预检 | 去掉「VER 必须等于目标版本」「同版本退出」「降级拦截」等门禁；`--version` 仅为部署标识，为空自动生成；`VER` 语义固定为“最近一次部署时间戳” |
| 19 | “已是最新”判断 | 改为遍历本次变更的 `*_IMAGE` 键与 `.env` 现值比较（短名/全名归一化）；全部一致且无增量 SQL 时退出 0 |
| 20 | 步骤 4 验证 | 按本次实际变更的 `*_IMAGE` 键逐个校验：`.env` 值等于目标引用，且对应容器以该镜像运行；任一不符触发自动回退（不再看 VER） |
| 21 | `record_version()` / 步骤 5 | 台账 entry 增加 `deployment_id` 与 `service_versions`；顶层补/更新 `service_versions` 快照（只改顶层，不改历史条目） |

关键点：

- **CLI 镜像不会被再次 `docker load`**：加载循环仍然只遍历 manifest 的 `MAN_IMG_TAG`；CLI 镜像要求 Jenkins 已 `docker pull` 并 retag 成 `.env` 使用的短名。
- 同时给 manifest 与 CLI 同名镜像时，`.env` 以 CLI 为准，回滚点/台账不会重复记录同一个键。
- `--skip-images` 与 CLI 镜像同时使用时，CLI 镜像仍然生效（这是显式指定，优先级最高）。
- `--retention` 只在升级成功后执行；失败升级不会触发清理。
- `--retention` 同时清理镜像标签：保留集合 = 最近 N 条 history 的 `*_IMAGE` + 当前 `.env` 的 `*_IMAGE` + 仍保留回滚点的 `images.json`；只处理 repo 名为 `callfans` / `callfans-*` 的镜像；第三方镜像与容器占用的镜像不动。
- **VER 不再是版本依据**：`VER` 只写“最近一次部署时间戳”；是否首次安装、是否已是最新、能否升级，全部按 `ADMIN_IMAGE` / `PLATFORM_IMAGE` 等镜像键比对。
- 锁文件优先放 `<数据目录>/.callfans/deploy.lock`；数据目录未确定时放 `ROOT_DIR/.deploy.lock`。

## 5. 新参数用法

### 5.1 install.sh

```bash
# 全新服务器（有 images/*.tar）
./install.sh -y --host-ip 172.25.1.214 \
             --version 20261123_153000 \
             --admin-image callfans-admin:20261123_153000

# 已运行但尚未纳入版本管理（无 .datadir/.env，或 .env 中 ADMIN_IMAGE 为空；Jenkins 首次纳入走这条）
./install.sh -y --skip-images --skip-db --host-ip 172.25.1.214 \
             --version 20261123_153000 \
             --admin-image callfans-admin:20261123_153000
```

### 5.2 upgrade.sh

```bash
# admin 单服务升级（无升级包）
./upgrade.sh --version 20261123_153000 \
             --admin-image callfans-admin:20261123_153000 \
             --skip-db -y --retention 3

# platform 单服务升级
./upgrade.sh --version 20261123_153000 \
             --platform-image callfans-platform:20261123_153000 \
             --skip-db -y --retention 3

# 原有整包升级方式不变
./upgrade.sh --package upgrade-20261123_153000 -y
```

### 5.3 rollback.sh（不改）

```bash
./rollback.sh --list
./rollback.sh -y                       # 最近一次升级前
./rollback.sh --point <回滚点目录> -y
```

## 6. 与 Jenkinsfile 的调用对应关系

### 6.1 callfans-admin（`d:\workspace-open\callfans-standard\Jenkinsfile`）

预检阶段由 Jenkins 在服务器执行（脚本不做拉取）：

```bash
docker pull 172.25.1.220/callfans/callfans-admin:<RELEASE_ID>
docker tag  172.25.1.220/callfans/callfans-admin:<RELEASE_ID> callfans-admin:<RELEASE_ID>
```

部署阶段：

```bash
# .env 不存在：全新安装
./install.sh -y --host-ip 172.25.1.214 \
             --version <RELEASE_ID> --admin-image callfans-admin:<RELEASE_ID>

# 有 .env 但缺少 .datadir：纳入版本管理
./install.sh -y --skip-images --skip-db --host-ip 172.25.1.214 \
             --version <RELEASE_ID> --admin-image callfans-admin:<RELEASE_ID>

# 已有部署（按 ADMIN_IMAGE 比对，不读 VER）：常规升级
./upgrade.sh --version <RELEASE_ID> \
             --admin-image callfans-admin:<RELEASE_ID> \
             --skip-db -y --retention 3
```

回滚阶段：

```bash
./rollback.sh --list
./rollback.sh --point "<ROLLBACK_POINT>" -y    # ROLLBACK_POINT 非空
./rollback.sh -y                               # ROLLBACK_POINT 留空
```

### 6.2 callfans-platform（`D:\workspace-open\callfans-platform\JenkinsFile`）

与 admin 完全一致，仅替换镜像参数：

```bash
./install.sh -y --skip-images --skip-db --host-ip 172.25.1.214 \
             --version <RELEASE_ID> --platform-image callfans-platform:<RELEASE_ID>

./upgrade.sh --version <RELEASE_ID> \
             --platform-image callfans-platform:<RELEASE_ID> \
             --skip-db -y --retention 3
```

### 6.3 参数一致性核对表

| Jenkinsfile 参数/命令 | 脚本参数 | 说明 |
| --- | --- | --- |
| `--version <RELEASE_ID>` | install / upgrade 均支持 | 部署标识（`YYYYMMDD_HHMMSS`），仅展示/回滚点命名，不参与版本判定 |
| `--admin-image callfans-admin:<ID>` | install / upgrade 均支持 | 短名 tag，需先 retag |
| `--platform-image callfans-platform:<ID>` | install / upgrade 均支持 | 同上 |
| `--skip-images` | install 支持 | 已运行现场，沿用本地镜像 |
| `--skip-db` | install / upgrade 均支持 | 不动数据库、不做 dump |
| `--retention 3` | upgrade 支持（默认 3） | 保留最近 3 个回滚点与镜像版本，并清理超出的自有标签 |
| `--host-ip 172.25.1.214` | install 支持 | 避免自动探测到错误网卡 |
| `-y` | 三个脚本均支持 | 非交互 |
| `./rollback.sh --point <目录>` | rollback 支持 | 无 `--to <版本>` |

### 6.4 返回码与结果输出（未变）

| 脚本 | 退出码 |
| --- | --- |
| install.sh | `0` 成功；`1` 失败 |
| upgrade.sh | `0` 成功；`1` 失败已自动回退；`2` 前置条件失败（含锁冲突）；`3` 自动回退失败 |
| rollback.sh | `0` 成功；`2` 参数/前置失败；`3` 回滚中断 |

三者仍输出 `CALLFANS_RESULT {json}`，并写 `<数据目录>/.callfans/last-run.json`。

## 7. 替换步骤

```bash
# 1. 备份原脚本
cd /home/callfans/callfans_standard
cp -a install.sh install.sh.bak.$(date +%Y%m%d_%H%M%S)
cp -a upgrade.sh upgrade.sh.bak.$(date +%Y%m%d_%H%M%S)

# 2. 上传新脚本（示例，按实际通道替换）
scp outputs/install.sh root@172.25.1.214:/home/callfans/callfans_standard/install.sh
scp outputs/upgrade.sh root@172.25.1.214:/home/callfans/callfans_standard/upgrade.sh

# 3. 赋权并做语法检查
chmod +x install.sh upgrade.sh
bash -n install.sh && bash -n upgrade.sh

# 4. 只读验证
./install.sh -h
./upgrade.sh -h

# 5. 预演（不写文件）
./upgrade.sh --version <RELEASE_ID> --admin-image callfans-admin:<RELEASE_ID> --skip-db --dry-run
```

正式发布前建议再跑一次 `--dry-run`，确认 `.env` diff 只有目标镜像键（正式执行后 `VER` 会更新为本次部署时间戳，不影响版本判定）；dry-run 的镜像清理只打印“将删除”的标签，不会执行 `docker rmi`。

## 8. 注意事项

1. **镜像必须先就绪**：脚本不会执行 `docker pull`；Jenkins 会在预检阶段拉取并 retag 成短名。Harbor 已配置免登录，服务器直接 `docker pull` 即可，无需 `docker login`，Jenkins 部署阶段也不做任何 registry 认证。
2. **`--skip-db` 的语义**：跳过增量 SQL 与 DB dump；本链路只换镜像，因此回滚点不含 `databases.sql`，符合“不做 DB 备份留存”。
3. **`--retention` 同时清理回滚点、`.env.bak.*` 与自有镜像标签**：镜像只处理 `callfans` / `callfans-*`；被任何容器（含已停止）占用的跳过；只删标签，image id 仅在无标签且无占用时删除；第三方镜像（mysql/redis/nginx/minio/tdengine/rabbitmq/xxl-job/xray/scrcpy 等）绝不触碰。
4. **VER 只表示“最近一次部署时间戳”**：`install.sh` / `upgrade.sh` / 两份 Jenkinsfile 都不得用它判断是否首次安装、是否最新、能否升级；一律按 `*_IMAGE` 键比对。
5. **锁的作用范围**：同一产品目录/数据目录。两个 Job 并发触发时，后到者退出 `2`，不会改 `.env`。
6. **manifest 方式仍然可用**：整包升级路径完全保留；CLI 参数只是在无包时新增一条通道。
7. **rollback.sh 不产出改版**：现有 `--list / --point / --default / -y` 已覆盖需求，避免无意义改动。
8. 本文档中的行号会随原脚本版本变化，代码内以 `# [CHANGE]` 注释为唯一锚点。
