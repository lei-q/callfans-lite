# CallFans Lite Linux x64 部署教程（v1.0.109）

> 适用：周末在 Linux 机器上安装 / 升级 CallFans Lite 桌面版。
> 版本：`1.0.109`（`v1.0.109` tag 构建产物）。上线前请确认 GitHub Actions 的 `v1.0.109` tag 构建已成功、Release 已生成安装包；如果 Actions 还在排队，先等待构建完成或使用当前最新已发布版本。

## 0. 部署前须知

### 支持范围

- 仅 **Linux x64（x86_64）**，不支持 ARM64。
- 系统：**Ubuntu 22.04+ / Debian 12+**（CI 基于 Ubuntu 22.04 构建，要求 glibc ≥ 2.35）。
- 需要图形桌面环境（GTK3 / X11 或 Wayland）；纯服务器可用 Xvfb 无头运行，见第 7 节。
- 安装包内置：Electron 外壳、JRE 17、后端 jar、前端、Redis 6.2.14、100 个随包 RPA 脚本。
- 安装包**不内置** adb、Node.js、Appium、Python 脚本环境：首次登录后在「运行环境检测」里按提示一键下载安装（需要联网）。
- 数据目录：`~/.callfans`（可用环境变量 `CALLFANS_HOME` 或 `-Dcallfans.home` 覆盖），卸载应用不会删除数据。
- 后端只监听 `127.0.0.1:13200`（被占用时自动选择 13200–13209 内的空闲端口），**不要对公网开放 13200**。
- 网络要求：能访问平台登录/控制台域名 `sso.callfansai.com`、`console.callfansai.com`；运行环境一键安装还需要访问 npmmirror / GitHub / Google 等下载源；应用更新访问 GitHub Releases。
- **应用表/表单表数据不在安装包里**：安装包自带的是随包种子数据；如果你需要与当前开发机一致的最新应用、表单、脚本表数据，见第 6 节的迁移/导入步骤。

### 两种安装包怎么选

| 安装包 | 适合场景 | 自动更新 |
|---|---|---|
| `CallFans-Lite-1.0.109-linux-x64.deb` | 固定 Linux 工作站，系统级集成、桌面菜单 | 应用内只能**打开系统安装器**，需要管理员确认安装，装完重启应用 |
| `CallFans-Lite-1.0.109-linux-x64.AppImage` | 便携使用、不想动系统、希望应用内一键更新 | 应用内下载并**自动替换 AppImage 后重启**（要求放在用户可写目录） |

---

## 1. 下载并校验安装包

在 Linux 机器上执行：

```bash
VERSION=1.0.109
BASE="https://github.com/lei-q/callfans-lite/releases/download/v${VERSION}"

mkdir -p ~/callfans-deploy && cd ~/callfans-deploy
curl -fL -O "$BASE/CallFans-Lite-${VERSION}-linux-x64.deb"
curl -fL -O "$BASE/CallFans-Lite-${VERSION}-linux-x64.AppImage"
curl -fL -O "$BASE/SHA256SUMS.txt"
```

校验（只校验已下载的两个文件）：

```bash
sha256sum -c SHA256SUMS.txt --ignore-missing
```

应看到 `CallFans-Lite-...-linux-x64.deb: OK`、`...AppImage: OK`。

如果 GitHub 直连慢，可以用浏览器或镜像前缀下载同一路径；无论从哪里下载，都必须用 `SHA256SUMS.txt` 校验哈希。

---

## 2. 安装系统依赖（Ubuntu / Debian）

```bash
sudo apt-get update
sudo apt-get install -y ca-certificates curl xdg-utils \
  libgtk-3-0 libnss3 libasound2 libgbm1 libxss1 libxtst6 \
  libatspi2.0-0 libnotify4 libsecret-1-0
```

说明：

- Ubuntu 24.04 若提示 `libasound2` 包不存在，用 `libasound2t64`（或直接执行 `sudo apt-get -f install -y` 自动补齐）。
- 跑 AppImage 还需要 FUSE：
  - Ubuntu 22.04：`sudo apt-get install -y libfuse2`
  - Ubuntu 24.04：`sudo apt-get install -y libfuse2t64`
  - 没有 FUSE 权限时应急：`APPIMAGE_EXTRACT_AND_RUN=1 ./CallFans-Lite-1.0.109-linux-x64.AppImage`
- 需要无显示器运行（服务器/远程机）：再装 `sudo apt-get install -y xvfb`。

---

## 3. 方式 A：安装 .deb（推荐固定工作站）

```bash
cd ~/callfans-deploy
sudo apt install -y ./CallFans-Lite-${VERSION}-linux-x64.deb
```

如果 `apt` 处理依赖失败，可换成：

```bash
sudo dpkg -i ./CallFans-Lite-${VERSION}-linux-x64.deb
sudo apt-get -f install -y
```

安装位置和启动：

- 程序目录：`/opt/CallFans Lite/`
- 可执行文件：`/opt/CallFans Lite/callfans-lite`
- 应用菜单里会出现 **CallFans Lite**；也可以终端启动：

```bash
"/opt/CallFans Lite/callfans-lite"
```

卸载（不会删除 `~/.callfans` 数据）：

```bash
sudo apt remove callfans-lite
```

升级：直接下载新版本 `.deb`，退出旧应用后 `sudo apt install -y ./CallFans-Lite-<新版本>-linux-x64.deb`。

---

## 4. 方式 B：使用 AppImage（便携 / 应用内自动更新）

```bash
mkdir -p ~/Applications
cp ~/callfans-deploy/CallFans-Lite-${VERSION}-linux-x64.AppImage ~/Applications/
chmod +x ~/Applications/CallFans-Lite-${VERSION}-linux-x64.AppImage
~/Applications/CallFans-Lite-${VERSION}-linux-x64.AppImage
```

注意：

- **必须放在当前用户有写权限的目录**（如 `~/Applications`），应用内自动更新会在同目录替换 AppImage；放在 `/opt`、`/usr/local` 等只读目录会提示“当前 AppImage 所在目录不可写”。
- 首次运行若报 FUSE 错误，按第 2 节安装 `libfuse2` / `libfuse2t64`；或用 `APPIMAGE_EXTRACT_AND_RUN=1` 临时启动（应急方式，自动更新建议改用正常 FUSE 方式）。
- 可以在桌面环境里创建快捷方式，或可选安装 AppImageLauncher 做桌面集成（非必需）。
- 升级：直接在应用内选择更新即可自动替换；也可以手动下载新 AppImage 覆盖旧文件。

---

## 5. 首次启动、登录与验证

### 5.1 启动

在图形桌面里点击 **CallFans Lite** 图标，或终端执行对应命令。首次启动需要等待约 10–20 秒（初始化数据库、迁移表结构、释放内置脚本）。

### 5.2 验证后端就绪

另开一个终端：

```bash
curl -i http://127.0.0.1:13200/auth/cloud/identity
```

返回 `200`（内容形如 `{"code":200,"bound":false,...}`）即后端已启动。

如果 13200 被占用，应用会自动换端口，可以用下面命令找实际端口：

```bash
ss -ltnp | grep -E '1320[0-9]'
grep -E "Tomcat started|Started AdminApplication" ~/.callfans/logs/callfans-standard.log | tail -5
```

### 5.3 检查数据目录

首次启动会自动创建：

```bash
ls -la ~/.callfans
# 主要目录：
#   db/app.sqlite        SQLite 数据库（应用/表单/任务/账号等所有本地数据）
#   logs/                运行日志
#   config/              本机配置（不含平台令牌时就重新登录生成）
#   runtime/             运行环境（随包 JRE/脚本释放、一键安装的 adb/Node/Python 等）
#   storage/             本地文件/图标存储
#   task-logs/           任务日志
```

检查随包脚本是否释放（v1.0.109 应为 100 个）：

```bash
ls ~/.callfans/runtime/scripts/by-id | wc -l
```

### 5.4 平台登录

1. 在应用登录页使用 **OneCloud 平台账号**登录（个人 consumer 或企业 business 账号）。
2. 企业管理员登录后，右上角头像菜单应看到 **成员菜单**（v1.0.109 新增）；可给本企业成员分配菜单权限。
3. 首次登录会弹「运行环境」检测提示：按引导安装 **adb、Node.js、Appium、Python 脚本环境**。一键安装完成后按提示重启应用，使环境变量生效。
4. 登录后回到「性能设置 / 运行环境」可查看版本核对结果：Appium 3.9.1、UiAutomator2 8.7.3、images-plugin 5.0.2、Node 26.15.1、Python 3.12.16。

### 5.5 查看日志排错

```bash
tail -n 100 ~/.callfans/logs/callfans-standard.log
tail -n 100 ~/.callfans/logs/backend-console.log
```

---

## 6. 数据迁移 / 初始化（按需）

> 安装包**不会**包含最新应用表、表单表和生产账号/任务数据。下面分两种场景。

### 场景 A：把当前开发机 / 旧机器的完整数据迁到 Linux

1. **先退出两端的 CallFans Lite**（确认 13200 端口没有进程）。
2. 在旧机器上备份并拷贝 SQLite 数据和需要保留的文件到 Linux：

```bash
# 旧机器
cp -a ~/.callfans/db/app.sqlite ~/.callfans/db/app.sqlite.backup-$(date +%Y%m%d-%H%M%S)
```

在 Linux 上：

```bash
mkdir -p ~/.callfans/db ~/.callfans/storage
scp user@old-machine:~/.callfans/db/app.sqlite ~/.callfans/db/app.sqlite
# 如需保留上传的素材/图标，可同步 storage 目录（体积较大，按需）
# rsync -av user@old-machine:~/.callfans/storage/ ~/.callfans/storage/
```

**不要拷贝 `runtime/` 目录**（内含旧系统的 JRE/adb/Python/Node 可执行文件，平台相关；Linux 启动时会释放自身 JRE/脚本，其他运行时在界面里重新一键安装）。

3. 启动 Linux 应用，自动执行数据库迁移（包含 V46 `cloud_identity` 新列）。
4. 重新用平台账号登录（这样会生成当前 Linux 机器的本机会话/平台令牌）。

### 场景 B：只把最新应用表、表单表、脚本表导入 Linux（不迁移账号/任务）

如果 Linux 是全新环境，只需要和当前数据一致的应用与功能配置：

1. 先启动一次应用，让它创建 `~/.callfans/db/app.sqlite`，然后**完全退出应用**（不要有 13200 监听）。
2. 从仓库或其他机器拷贝以下文件到 Linux 临时目录（例如 `~/callfans-data/`）：
   - `scripts/import_csv.py`
   - `scripts/import_rpa_process.py`
   - `social_application_management.csv`
   - `social_app_form.csv`
   - `rpa_process.csv`（即导出的 `rpa_process (1).csv`）
3. 在 Linux 上执行（脚本会在导入前自动备份数据库）：

```bash
cd ~/callfans-lite   # 或你放 scripts 的仓库目录
python3 -I scripts/import_csv.py \
  --db ~/.callfans/db/app.sqlite \
  --csv-dir ~/callfans-data \
  --tables social_application_management,social_app_form \
  --replace

python3 -I scripts/import_rpa_process.py \
  --db ~/.callfans/db/app.sqlite \
  --csv ~/callfans-data/rpa_process.csv
```

4. 重新启动应用。
5. 备注：随包脚本（`backend/admin/src/main/resources/lite/scripts/by-id`）已随 v1.0.109 安装包发布，无需再手工导入脚本文件；上面的 `import_rpa_process.py` 同步的是 `social_rpa_process` 表数据，供任务/脚本表查询一致使用。应用表若之前在本机开过 `onecloud_enabled` 开关，导入后可手工恢复：

```bash
sqlite3 ~/.callfans/db/app.sqlite \
  "UPDATE social_application_management SET onecloud_enabled=1 WHERE id=1914227029104939009;"
```

### 升级前备份（推荐每次升级都做）

```bash
# 先退出应用
cp -a ~/.callfans/db/app.sqlite ~/.callfans/db/app.sqlite.$(date +%Y%m%d-%H%M%S).bak
cp -a ~/.callfans/config ~/.callfans/config.$(date +%Y%m%d-%H%M%S).bak 2>/dev/null || true
```

### 回滚

- **AppImage**：把旧版 AppImage 文件换回来（或重新下载旧版本）；
- **deb**：`sudo apt install -y ./CallFans-Lite-1.0.108-linux-x64.deb`；
- 再把上面的 `app.sqlite` 备份覆盖回 `~/.callfans/db/app.sqlite`（覆盖前先确认应用已退出）。

---

## 7. 无桌面环境运行（Xvfb + systemd，可选）

CallFans Lite 是 Electron 桌面程序，服务器没有显示器时需要虚拟帧缓冲 Xvfb。

临时启动（适合周末人工操作）：

```bash
sudo apt-get install -y xvfb
xvfb-run -a --server-args="-screen 0 1920x1080x24" \
  "/opt/CallFans Lite/callfans-lite" --no-sandbox --disable-gpu --disable-dev-shm-usage
```

长期运行（示例，按实际用户和路径修改；首次登录/环境安装建议先在有桌面的环境完成并确认登录态）：

```ini
# /etc/systemd/system/callfans-lite.service
[Unit]
Description=CallFans Lite
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=callfans
Environment=HOME=/home/callfans
ExecStart=/usr/bin/xvfb-run -a "/opt/CallFans Lite/callfans-lite" --no-sandbox --disable-gpu --disable-dev-shm-usage
Restart=on-failure
RestartSec=5

[Install]
WantedBy=multi-user.target
```

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now callfans-lite
sudo systemctl status callfans-lite
curl -i http://127.0.0.1:13200/auth/cloud/identity
```

说明：

- `--no-sandbox` 只建议在无法启用 Chromium sandbox 的环境（容器 / root / 部分服务器）临时使用；普通桌面用户优先不加。
- 无头模式看不到界面，登录/运行环境首次安装建议通过 VNC/RDP/临时 X11 转发完成；`xdg-open` 打开 deb 的更新方式在无桌面环境不可用，建议手动下载 deb 升级。
- 后端只监听回环地址，不要改用 `0.0.0.0` 对外暴露。

---

## 8. 常见问题排查

| 现象 | 处理 |
|---|---|
| AppImage 提示 `dlopen(): error loading libfuse.so.2` | 安装 `libfuse2`（Ubuntu 24.04 为 `libfuse2t64`），或临时 `APPIMAGE_EXTRACT_AND_RUN=1` 启动 |
| 启动报 SUID sandbox / root 运行错误 | 用普通用户运行；必须 root/容器时加 `--no-sandbox` |
| 缺共享库 / 窗口起不来 | 执行第 2 节依赖安装；deb 用 `sudo apt-get -f install -y`；`ldd` 查看缺失库 |
| 窗口黑屏 / 撕裂 / GPU 报错 | 启动加 `--disable-gpu`；Wayland 可试 `--ozone-platform=x11` |
| 13200 被占用 | 应用会自动选 13200–13209 的端口；`ss -ltnp | grep 1320` 查实际端口；登录回调白名单支持 13200–13209 |
| 登录失败 / 平台接口不可达 | 检查能否访问 `sso.callfansai.com`、`console.callfansai.com`；检查系统代理和 DNS |
| 成员菜单提示租户信息获取失败 / 成员列表 Not Found | 确认版本为 v1.0.109 且企业账号重新登录过；查看 `callfans-standard.log` 中 `LiteEnterpriseMembersService` 日志 |
| 运行环境检测提示 adb/Appium/Python 未就绪 | 在「运行环境」卡片按提示一键安装，装完重启应用；确认磁盘与网络正常 |
| 自动更新提示 AppImage 目录不可写 | 把 AppImage 移到 `~/Applications/` 等用户可写目录后重试；deb 更新会打开系统安装器，安装后手动重启应用 |
| 想恢复干净状态 | 退出应用，将 `~/.callfans` 改名备份（如 `~/.callfans.bak`），重新启动会自动重建 |

日志位置：`~/.callfans/logs/callfans-standard.log`、`~/.callfans/logs/backend-console.log`、`~/.callfans/logs/update-install.log`。

---

## 9. 周末部署检查清单

- [ ] 确认 GitHub Actions `v1.0.109` tag 构建成功，Releases 已有 `linux-x64.AppImage` / `linux-x64.deb` 和 `SHA256SUMS.txt`
- [ ] 目标机确认：`uname -m` 为 `x86_64`，Ubuntu 22.04+/Debian 12+，有桌面环境或已准备 Xvfb
- [ ] 备份目标机旧数据 `~/.callfans/db/app.sqlite` 和 `~/.callfans/config`
- [ ] 下载并 `sha256sum -c SHA256SUMS.txt --ignore-missing` 全部 OK
- [ ] 安装 `.deb` 或放置可写目录的 `.AppImage`，启动后 `curl` 返回 200
- [ ] 如需保留历史数据/最新应用表单：按第 6 节迁移或导入，并确认备份存在
- [ ] 登录平台账号，验证设备/账号/任务列表；企业管理员验证头像菜单「成员菜单」
- [ ] 运行环境检测通过（adb / Node / Appium / Python），按提示重启应用
- [ ] 记录回滚包（旧版本 deb/AppImage）与数据库备份路径
