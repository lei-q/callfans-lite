# backend/libs —— 公网 Maven 上没有的内部依赖（com.gy:*）

backend 依赖 5 个只存在于公司内网 Nexus（<内网 Nexus 地址>，`maven-snapshots`）的制品，Maven Central 上没有：

| 制品 | CI 里怎么解决 |
|---|---|
| `com.gy:callfans-tools:1.0.1-SNAPSHOT`（BOM/父 POM） | 私有归档（见下）里的 file:// 仓库 |
| `com.gy:tools-queue` / `tools-event` / `tools-android` | 同上（业务代码真实在用，不能省） |
| `com.gy:tools-oss` | `stubs/tools-oss`：**编译期桩**，CI 里 `mvn install` 进本地仓库。只有公开签名，不含凭据。真实 tools-oss 的字节码带写死的 MinIO 凭据，不能进仓库/安装包；运行时由 admin 模块里同名的 `OssUtil`/`OssConfig` 取代，并且 spring-boot 打包时已排除该 jar |

## 私有归档（不入库）
仓库 `.gitignore` 忽略了 `backend/libs/maven-repo/`，预编译 jar 不随源码公开。CI 通过 `scripts/ci/fetch-private-deps.sh` 取得：
1. 本地：把 `callfans-tools`(pom)、`tools-queue`、`tools-event`、`tools-android` 放进 `backend/libs/maven-repo/com/gy/<artifact>/1.0.1-SNAPSHOT/`（来源：内网 Nexus 或有这些制品的机器的 `~/.m2`）；
2. 运行 `scripts/ci/pack-private-deps.sh` 得到 `gy-tools-repo.tar.gz` 和它的 SHA256；
3. 把归档上传到**私有**位置（例如另一个私有仓库的 Release 资产），在 GitHub 仓库里配置：
   - Variables：`GY_TOOLS_ARCHIVE_URL`、`GY_TOOLS_ARCHIVE_SHA256`
   - Secret（可选，私有下载需要）：`GY_TOOLS_TOKEN`
4. CI 下载后**校验 SHA256**，再解压到 `backend/libs/maven-repo/`。

若私有仓库决定直接提交这些 jar，把 `.gitignore` 里那行删掉即可，CI 发现目录已存在就不会下载。
