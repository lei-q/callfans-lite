# CI/CD：构建六种安装包（Windows / macOS / Linux）

工作流：`.github/workflows/build.yml`。仓库：github.com/lei-q/callfans-lite（main 分支）。

## 1. 产物与命名

| 平台 | 文件 | 说明 |
|---|---|---|
| Windows x64 | `CallFans-Lite-<版本>-win-x64.exe` | NSIS 安装程序（electron-builder） |
| Windows arm64 | `CallFans-Lite-<版本>-win-arm64.exe` | 同上，Electron 与内置 JRE 为 arm64 原生 |
| macOS Intel | `CallFans-Lite-<版本>-mac-x64.dmg` | |
| macOS Apple 芯片 | `CallFans-Lite-<版本>-mac-arm64.dmg` | |
| Linux x64 | `CallFans-Lite-<版本>-linux-x64.AppImage` | 免安装 AppImage，支持应用内自动替换更新 |
| Linux x64 | `CallFans-Lite-<版本>-linux-x64.deb` | Debian/Ubuntu 安装包；更新时打开系统安装器安装 |

版本号：tag `v1.2.3` → `1.2.3`；手动运行可填写；否则 `0.0.0-ci.<run_number>`。版本写入 Electron 应用的 `package.json`（macOS 还写入 Info.plist）。

## 2. 工作流结构

触发：push 到 `main`、`pull_request`、`workflow_dispatch`（可输入版本号与 `uiauto_ref`）、推送 `v*` tag。

```
version ──┐
          ├─> uiauto-wheel (matrix ×4) ──> core ──┐
          │                                       ├─> package (matrix) ──> release（仅 v* tag）
          └───────────────────────────────────────┘
```

- **version**：计算并校验版本号，并生成 package 矩阵（PR 只跑 win-x64 + mac-arm64，其余事件五平台，含 linux-x64）。
- **uiauto-wheel**（五平台，含 Linux x64）：从 Gitee 拉取 `sma_autoui`（需要 Secrets `GITEE_USER` / `GITEE_TOKEN`），原生用 Nuitka 编译全部模块产出加固 wheel。缓存 `sma_autoui/dist` 与模块级增量编译缓存 `.uiauto-build-cache`（`SMA_AUTOUI_BUILD_CACHE`）：同一 uiauto 提交直接命中；新提交通过 `restore-keys` 复用上次缓存，只重编改动模块。
- **core**（ubuntu）：需要 `uiauto-wheel`；缓存 pnpm store → `scripts/build-frontend.sh`（pnpm 10.12.4，**强制公网 npm 源**）→ 缓存 Maven 仓库（`m2-ubuntu-v1-*`）与 `backend/libs/maven-repo` → `scripts/ci/fetch-private-deps.sh`（取内部依赖 + 构建 tools-oss 桩）→ 下载五个平台 uiauto wheel 覆盖内置 → `mvn -pl admin -am package` → 检查 jar（含前端 index.html、不含 tools-oss/credentials.json，且包含五个平台的 sma-autoui wheel）→ 上传 `backend-jar`。前后端是平台无关的，只构建一次，平台共用。
- **package**（矩阵）：下载 jar → 装对应架构的 JDK → 打包 → 上传 `installer-<id>`（保留 14 天）。
  `pull_request` 只跑 `win-x64` 与 `mac-arm64`；main / tag / 手动运行跑四平台全量（`matrix.pr` 标记控制）。
- **release**（仅 tag，唯一有 `contents: write` 的 job）：校验六个安装包齐全，生成 `SHA256SUMS.txt`，用 `gh release create` 创建 Release（版本带 `-` 则标预发布）。

默认权限 `contents: read`。第三方 action 固定到主版本（checkout/setup-java/setup-node/cache/upload-artifact/download-artifact 的 v4）。

| id | runner | 说明 |
|---|---|---|
| mac-arm64 | `macos-26` | Apple 芯片原生 |
| mac-x64 | `macos-15-intel` | `macos-13` 已被 GitHub 停用（2025-12），所以用最后一代 Intel runner。确认方法见 build.yml 顶部注释；标签失效时改 matrix 里的 `runner` |
| win-x64 | `windows-latest` | |
| win-arm64 | `windows-11-arm`（可用仓库变量 `WIN_ARM64_RUNNER` 覆盖） | 见第 6 节；PR 不跑，main/tag 跑 |
| linux-x64 | `ubuntu-22.04` | Electron AppImage + deb；glibc 基线由 runner 决定（≥2.35，Ubuntu 22.04+/Debian 12+） |

## 3. 各平台打包做法与差异

| | macOS | Windows | Linux |
|---|---|---|---|
| 脚本 | `scripts/package-desktop-mac.sh`（本机与 CI 共用；参数见脚本头注释） | `scripts/package-desktop-win.ps1` | `scripts/package-desktop-linux.sh` |
| 外壳 | 复制 `Electron.app` 并改 Info.plist（不用 electron-builder，保持本机原有产出） | electron-builder（`desktop/electron-builder.yml`，NSIS，`--x64`/`--arm64`） | electron-builder（AppImage + deb，`--x64`） |
| JRE | `jlink` 用 runner 同架构 JDK（Temurin 17） | `jlink`；x64 用 x64 JDK，arm64 原生 runner 用 arm64 JDK（Zulu 17，Temurin 17 无 Windows aarch64） |
| Redis | `scripts/build-redis-mac.sh` 从 Redis 6.2.14 官方源码（SHA256 钉死）编译 arm64+x86_64 通用二进制，按脚本哈希缓存 | `scripts/ci/fetch-redis-win.ps1` 下载 tporadowski/redis 5.0.14.1（x64），校验 SHA256 |
| 签名 | 默认 ad-hoc；配置 secrets 后用 Developer ID + hardened runtime，可选公证 | 默认不签名；配置 `WIN_CSC_*` 后 electron-builder 自动签名 |
| 安装位置 | 拖进 /Applications | 默认 `%LOCALAPPDATA%\Programs\CallFans Lite`（每用户，无需管理员；向导里可改目录），创建桌面与开始菜单快捷方式 |

内置资源布局（与 `desktop/main.js` 的 `resPath()` 一致，**未改 main.js**）：
`<resources>/backend/{runtime/bin/java[.exe], callfans-lite.jar, redis-server[.exe], streaming-server/app.mjs}`。
- macOS：`CallFans Lite.app/Contents/Resources/backend/`
- Windows：`<安装目录>\resources\backend\`（electron-builder `extraResources`）
- Linux：`<安装目录或 AppImage 解包目录>/resources/backend/`（deb 安装到 `/opt/CallFans Lite/`，可执行文件 `callfans-lite`）

运行时下载的 adb / scrcpy-server / xray 等由后端首次使用时按需下载（不在安装包里）：adb 的 Windows 包是 x86 二进制、xray 在 Windows 上固定取 `Xray-windows-64`，arm64 Windows 上都经系统模拟运行（后端代码如此，CI 不涉及）。

## 4. 如何发版

```bash
git tag v1.0.0 && git push origin v1.0.0
```
tag 触发完整构建，成功后在 GitHub Releases 出现六个安装包与 `SHA256SUMS.txt`。普通 push / PR 只上传 artifacts（保留 14 天）。手动运行：Actions → build → Run workflow，可填版本号。

## 5. 可选 Secrets / Variables

不配置时：macOS ad-hoc 签名、Windows 不签名，构建照常成功。

| 名称 | 类型 | 用途 |
|---|---|---|
| `GITEE_USER`、`GITEE_TOKEN` | Secrets（**必需**，uiauto-wheel job 使用） | Gitee 私有仓库 `sma_autoui` 只读令牌 |
| `GY_TOOLS_ARCHIVE_URL`、`GY_TOOLS_ARCHIVE_SHA256` | Variables（**必需**，见第 7 节） | 内部依赖归档的地址与 SHA256 |
| `GY_TOOLS_TOKEN` | Secret（下载私有归档时需要） | 只经环境变量传给 curl |
| `WIN_ARM64_RUNNER` | Variable | 覆盖 win-arm64 的 runner；设为 `windows-latest` 即启用交叉打包 |
| `MAC_CERT_P12_BASE64`、`MAC_CERT_PASSWORD`、`MAC_SIGN_IDENTITY` | Secrets | Developer ID Application 证书（base64 的 .p12）、密码、证书名 |
| `APPLE_ID`、`APPLE_APP_PASSWORD`、`APPLE_TEAM_ID` | Secrets | 公证（App 专用密码）；三者齐全且已签名才公证并 staple |
| `WIN_CSC_LINK`、`WIN_CSC_KEY_PASSWORD` | Secrets | Windows 代码签名证书（electron-builder 的 CSC_LINK / CSC_KEY_PASSWORD） |

工作流里不含任何凭据；secret 经 `env` 中转后在 step 里判断。

## 6. 已知限制

- **Linux 仅提供 x64**：基于 `ubuntu-22.04` runner 构建，需要 glibc ≥ 2.35（Ubuntu 22.04+ / Debian 12+）；AppImage 支持应用内自动替换更新，deb 更新时交给系统安装器（不自动提权）。
- **macOS 未公证时**：首次打开需右键「打开」，或在「系统设置 → 隐私与安全性」里放行。
- **Windows 未签名**：SmartScreen 会提示「未知发布者」，点「更多信息 → 仍要运行」。
- **Windows arm64 的 Redis**：Windows 官方没有 Redis，现成构建只有 x64 的 tporadowski 5.0.14.1，arm64 靠 Windows 11 的 x64 模拟运行（Windows 10 arm64 不支持 x64 模拟）。原生 arm64 Redis 需要自行构建（PLAN §4.2.17 的待办）。
- **Windows 的 Redis 是 5.0.x，macOS 是 6.2.14**：PLAN 里的兼容性验证（Redisson 锁、4 段 Lua）是在 6.2.11 上做的，5.0.14.1 **未验证**；后端生成的 redis 配置（bind/requirepass/appendonly/save）5.0 都支持。
- **win-arm64 runner**：`windows-11-arm` 对公开仓库免费，私有仓库是否可用/计费请在 Settings → Actions → Runners 和账单页确认。回退：仓库变量 `WIN_ARM64_RUNNER=windows-latest` → 在 x64 机器上用 arm64 JDK 的 jmods 做 jlink 交叉打包，electron-builder 用 `--arm64`（在 macOS 上已验证 electron-builder 能产出 arm64 的 NSIS 安装包；jlink 交叉未实测，两个 JDK 必须同一发行版/版本，所以都用 Zulu）。交叉产物在 CI 里无法运行冒烟测试。
- 打包时不跑后端单元测试（`-DskipTests`）。
- CI 缓存：pnpm store 按 `frontend/pnpm-lock.yaml` 缓存；Maven 本地仓库用 `m2-ubuntu-v1-<pom hash>` 独立缓存；内部依赖 `backend/libs/maven-repo` 按脚本哈希与归档 SHA256 缓存；uiauto wheel 按 uiauto commit 缓存，并用 `.uiauto-build-cache` 在 uiauto 提交间复用未改动模块的 Nuitka 编译产物。
- fork 来的 PR 拿不到 secrets，内部依赖下载会失败（私有仓库一般不涉及）。

## 7. 阻塞点排查结果（公网 Maven 依赖）

方法：读 pom；在本机用 `dependency:list` 列出 `admin` 及其依赖模块的 261 个第三方制品，逐个到 Maven Central 请求 pom；并用「仅 Central + 空本地仓库」实际构建了一次。

- `backend/pom.xml` 的 `<repositories>` 指向内网 Nexus `http://<内网 Nexus 地址>:8081`（CI 不可达）和阿里云；`<distributionManagement>` 也指向内网。**处理**：不改 pom，新增 `.github/maven-settings.xml`，把 `nexus`、`aliyun` 镜像到 Maven Central（`mvn -s` 使用），避免对内网地址等待超时。
- **公网（Maven Central）上不存在的依赖**：只有 `com.gy` 一组（均为 `1.0.1-SNAPSHOT`，原来只在内网 Nexus 的 snapshots 库里）。其余 255 个制品（含 `pro.fessional:kaptcha`、`com.xuxueli:xxl-job-core`、`org.apktool` 等）Central 上都有。`cn.callfans.cj:callfans-job-*` 只出现在 dependencyManagement 里，实际依赖树不用。

| 制品 | 被谁引用 | 能否省略 | 方案 |
|---|---|---|---|
| `com.gy:callfans-tools`（BOM / 父 POM） | 根 pom dependencyManagement（import）；tools-* 的 parent | 否 | 私有归档 |
| `com.gy:tools-queue` | `commons`（`DelayQueue`） | 否 | 私有归档 |
| `com.gy:tools-event` | `commons`（延迟事件发布） | 否 | 私有归档 |
| `com.gy:tools-android` | `commons`（`com.gy.android.cmd.*`、`ExecLocal` 等大量使用） | 否 | 私有归档 |
| `com.gy:tools-oss` | `commons`；social-server / mobile-server / admin 编译期使用 `OssUtil`、`OssConfig`、`OssVO` | 编译期需要，运行时已被 admin 的同名类取代并在打包时排除 | **编译期桩**（`backend/libs/stubs/tools-oss`，公开源码，CI 里 `mvn install`）。**不能把真实 jar 入库**：其字节码和 `credentials.json` 带写死的 MinIO 凭据 |

**私有归档**：`.gitignore` 已忽略 `backend/libs/maven-repo/`（预编译 jar 不随源码公开）。做法见 `backend/libs/README.md`：用 `scripts/ci/pack-private-deps.sh` 把 4 个制品打成 `gy-tools-repo.tar.gz` 并得到 SHA256，上传到私有位置，把 URL 和 SHA256 配进仓库变量。CI 下载后强制校验哈希才解压；变量缺失或哈希为占位值会明确失败。若私有仓库愿意直接提交这些 jar，删掉 `.gitignore` 里那一行即可，CI 发现目录已存在就不下载。长期建议：把它们发布成有固定版本号的制品（私有 Packages/Nexus），然后改 pom。

**结论**：在配置了私有归档变量后，CI **能**构建后端。已在本机做了同等验证：全新本地仓库 + 仅 Central 镜像 + 3 个内部 jar 的 file:// 仓库 + 从源码构建的 tools-oss 桩，`mvn -DskipTests -pl admin -am package` BUILD SUCCESS（生成 `callfans-standard.jar`）。**未配置归档变量时 CI 必然失败**——这是目前唯一的硬阻塞。

前端：`pnpm-lock.yaml`（v9）没有 resolved 地址，所有包按 integrity 校验，`pnpm install --frozen-lockfile --lockfile-only` 通过、锁文件未变化；`frontend/.npmrc` 写的是 npmmirror，工作流设了 `npm_config_registry=https://registry.npmjs.org`（已验证环境变量优先于 .npmrc）。`desktop/package-lock.json` 里原有 70 个 resolved 指向 npmmirror，已统一改为 registry.npmjs.org（integrity 不变），CI 里 `npm ci --replace-registry-host=always`。desktop 依赖：electron 33.4.11（postinstall 从 GitHub 下载二进制）、electron-builder 25.1.8（运行时从 GitHub 下载 NSIS 等工具）。

## 8. 首次运行前需要确认

1. **配置内部依赖归档**（第 7 节）：打包、上传、设置 `GY_TOOLS_ARCHIVE_URL` / `GY_TOOLS_ARCHIVE_SHA256`（以及私有下载需要的 `GY_TOOLS_TOKEN`）。
2. **Windows Redis 哈希**：`scripts/ci/fetch-redis-win.ps1` 里的 SHA256 是我在本机下载 `Redis-x64-5.0.14.1.zip` 算出的（`018ea18a…ccf`），**请从另一个网络环境独立核对一次**，并确认该构建的许可（tporadowski/redis 沿用 BSD-3）可接受；脚本里没有 `TODO_VERIFY_SHA256` 占位，但若你想强制人工确认，可把常量改回该占位值，脚本会明确失败。
3. `macos-15-intel` 在你的账号/私有仓库下是否可用（Intel Mac 是计费 runner，倍率更高）。
4. `windows-11-arm` 在私有仓库下是否可用；不可用就设 `WIN_ARM64_RUNNER=windows-latest` 走交叉打包。同时确认 `actions/setup-java` 能在 Windows arm64 上装 Zulu 17 aarch64（未实测）。
5. **Windows 内置 Redis 5.0.14.1 与后端的兼容性**（Redisson、Lua）需要在 Windows 上实测，PLAN 的验证是 6.2.11。
6. Windows 冒烟测试（`scripts/ci/smoke-install-win.ps1`）：静默安装（`/S`，使用默认 `LOCALAPPDATA\Programs` 目录，不传 `/D=`），只检查预期目录的关键文件并执行内置 `java -version`；不做全盘递归扫描，Defender/事件日志只在失败时采集。已设为硬门禁（失败阻断），原生 Windows job（win-x64、win-arm64）都会执行，交叉打包时自动跳过。
7. 首次跑通后，到真机上验证 4 个安装包能启动（本机只验证了 mac arm64 的 dmg 能生成，未启动应用）。
8. 如需正式分发：准备 Apple Developer ID 证书/公证凭据与 Windows 代码签名证书（第 5 节）。macOS 签名/公证流程**未实测**。

## 9. 本地复现

```bash
# macOS（本机 arm64，沿用原有默认：IntelliJ 的 mvn 离线构建、/Users/leo/path/jdk）
scripts/package-desktop-mac.sh /path/to/redis-server [版本号]
# 指定目标架构/JDK、跳过后端构建、输出目录（CI 就是这样调用的）
PACKAGE_ARCH=x64 PACKAGE_JDK=/path/to/x64/jdk SKIP_BACKEND_BUILD=1 OUT_DIR=/tmp/out \
  scripts/package-desktop-mac.sh dist/redis-server 1.0.0      # 注意 desktop/ 里 npm_config_arch=x64 npm ci

# Windows（PowerShell）
scripts\ci\fetch-redis-win.ps1 -OutDir dist\redis-win
scripts\package-desktop-win.ps1 -Arch x64 -RedisExe dist\redis-win\redis-server.exe -Version 1.0.0

# Linux（x64，需在 Linux 上运行；CI 会自动执行同样的步骤 + 冒烟测试）
scripts/build-redis-linux.sh dist/redis-server-linux-x64
PACKAGE_JDK=/path/to/jdk17 SKIP_BACKEND_BUILD=1 SKIP_RPA_SCRIPTS_SYNC=1 \
  scripts/package-desktop-linux.sh dist/redis-server-linux-x64 1.0.0
bash scripts/ci/smoke-install-linux.sh 1.0.0 x64
```

### 随包 RPA 脚本（打包前自动同步）

两个桌面打包脚本在「构建后端」之前都有 **0/5 同步 RPA 脚本** 步骤：调生产 RPA 接口
（`RPA_SCRIPTS_BASE_URL`，默认 `https://10.17.1.51/rpa/v1`）分页拉 `/processes/` 列表、
逐个取 `/processes/{id}/` 的 `code`，按 32 位 id 写 `backend/admin/src/main/resources/lite/scripts/by-id/*.py`
（内容不同才覆盖，`--prune` 删掉接口里已不存在的旧脚本，保留 `scripts/legacy-by-id.txt` 补录脚本）。

- 本地打包：默认同步，**失败即中止**（避免打出旧脚本的包）；
- 离线打包：设 `SKIP_RPA_SCRIPTS_SYNC=1`（Windows 用 `-SkipRpaScriptsSync`），使用仓库里已有的脚本；
- CI：用 `SKIP_BACKEND_BUILD=1` 先构建后端，此时会自动跳过同步（GitHub runner 也到不了内网）；
  发版前在本地跑一次同步并提交，CI 打的包就带最新脚本；
- 也可以单独跑：`python3 -I scripts/fetch_rpa_scripts.py --base-url https://10.17.1.51/rpa/v1 --out backend/admin/src/main/resources/lite/scripts/by-id --prune --insecure`。

后端构建（带 CI 的 Maven 配置）：
```bash
scripts/build-frontend.sh                         # 本机会用 frontend/.npmrc 的 npmmirror；要公网源就设 npm_config_registry
export GITHUB_WORKSPACE="$PWD"                    # maven-settings.xml 里用到
scripts/ci/fetch-private-deps.sh                  # 需要 backend/libs/maven-repo 已就位，或设置 GY_TOOLS_ARCHIVE_*
cd backend && mvn -s ../.github/maven-settings.xml -DskipTests -pl admin -am package
```
