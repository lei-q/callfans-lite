# 云机 ADB 连接说明

## 一句话结论

云机的 ADB 走平台公开 SSH 网关的端口转发。通道**监听 `0.0.0.0:端口`**，
每台云机只有端口不一样（端口从 5555 起算）：

```bash
adb connect 0.0.0.0:5555      # 第 1 台云机（连接的是部署后端的那台机器）
adb connect 0.0.0.0:5556      # 第 2 台云机
adb devices
```

这跟开放平台控制台「连接云机 ADB → Linux」页给的是同一套用法
（`-L 0.0.0.0:5555:adb.target:4444` + `adb connect <服务器地址>:5555`），
不用改云机的 IP，也不用把云机 IP 挂到网卡上。
监听 `0.0.0.0` 意味着这个端口对所有网卡开放，RPA 在哪台机器上都能连上。

**应用自己只建通道，不碰云机的 ADB**（默认行为，`callfans.cloud.adb.channel-only=true`）：
应用不 `adb connect` 云机、也不对云机跑任何 adb 指令，
通道建好之后只做一次 `adb disconnect`，把云机唯一那条 ADB 传输让给真正要用它的客户端（RPA）。
原因见「只建通道模式」一节。

地址由后端服务保活任务自动回写到 `mobile_device.conn_ip` / `conn_port`，
前端设备详情、矩阵设备卡上显示的就是它（`conn_ip` 是 `0.0.0.0`，`conn_port` 是这台云机占的端口）。

> ⚠️ **同一套云机只能由一个应用实例维护。** 两个实例同时保活同一台云机时，
> 双方会互相作废对方的 ADB 会话（平台一个云机同时只允许一条通道生效），
> 结果是隧道每隔一分钟断一次、ADB 怎么也连不上。详见「多实例部署」一节。

## 地址是怎么来的

后端为每台云机建一条 SSH 端口转发，隧道在本机监听一个独立端口：

```
服务器 0.0.0.0:5555  ←SSH 隧道→  平台网关  →  adb.target:4444（云机里的 adbd）
```

本地端口由应用自己监听，和 SSH 会话分开：平台网关在 ADB 客户端断开之后会把这条 SSH
断掉（控制台里显示「等待重连」），但本机端口不会跟着消失；下一个 `adb connect` 连进来时，
应用用**原会话的凭据按需重连 SSH** 再转发（`CloudAdbSshGateway#ensureSession`）。
这样 RPA 任何时刻连过来都不会 `Connection refused`，控制台里的「等待重连」
只表示当前没有客户端挂着，不代表隧道坏了。

- 端口区间从 `callfans.cloud.adb.local-port`（默认 5555）起算，
  一共 `callfans.cloud.adb.publish-port-count` 个（代码默认 20，compose 里给到 1024），
  按 1024 算就是 5555 ~ 6578；
- 端口按云机编号**稳定分配**：同一台云机重启前后都是同一个端口，
  运维照着 `conn_port` 就能连，不用记哪台云机对应哪个端口；
- 对外公布的地址固定是 `0.0.0.0`，跨容器重建也不变。

> **和控制台的 `0.0.0.0:5555` 是同一个口径**，只是端口不一样：
> 控制台一次只让人连一台云机，所以固定用 5555；
> 应用一次管着整批云机，多台不能抢同一个本地端口，所以按云机分配
> 5555、5556、5557…… 表里（`mobile_device.conn_ip` / `conn_port`）记的就是这个地址：
> `conn_ip` = `0.0.0.0`，`conn_port` = 这台云机占的端口。
>
> 表里的地址**只有通道真的建起来时才会写**。设备离线（多半是通道被同一台云机的
> 另一条会话占着）时不会把一个连不通的地址写进去，避免照着表连却一直失败。
> 部署时记得把 `CALLFANS_CLOUD_ADB_PUBLISH_HOST` 设成 `0.0.0.0`：
> 设成 `auto` 时应用会自动探测容器网卡地址（`172.19.0.2` 这种），
> 容器一重建就变，控制台给的命令也就对不上了。

对应配置：
| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `callfans.cloud.adb.local-address-mode` | `publish` | 本地地址方案。`publish`=每台云机一个端口、对外公布 `0.0.0.0:端口` |
| `callfans.cloud.adb.publish-host` | `0.0.0.0` | 对外公布的地址。要让局域网里别的机器连才改成具体 IP |
| `callfans.cloud.adb.bind-address` | `0.0.0.0` | 隧道在本机 bind 的地址。桥接网络必须 `0.0.0.0`；host 网络下 RPA 要从别的机器连，也得 `0.0.0.0` |
| `callfans.cloud.adb.local-port` | `5555` | 端口起点 |
| `callfans.cloud.adb.publish-port-count` | `1024` | 端口数量，区间是 `local-port` ~ `local-port + 1023` |

> 历史方案：`device-ip` / `auto` / `loopback` 会把云机的平台内网 IP 挂到回环网卡上、
> 用「云机 IP:5555」对外。现在不用了 —— 那个 IP 是平台内网地址，
> 只能靠往回环网卡上挂别名才能用，容器里还要 `NET_ADMIN`，
> 跨重启、跨机器都不稳。保留代码只是为了兼容老配置。

## 部署要求（Docker Compose）

### 方式 A：host 网络（推荐）

隧道直接待在宿主机的网络命名空间里，宿主机上 `0.0.0.0:5555` 就是隧道端口，
**不用发布任何端口**。而且容器和应用用的是同一套 adb 服务（`127.0.0.1:5037`），
一台云机在 adb 里只挂一条连接，不会出现「容器里 device、宿主机 offline」。

```yaml
services:
  admin:
    network_mode: host        # 与宿主机共享网络命名空间
    volumes:
      # 云机 ADB 通道的配置在 conf/application.yml 里（callfans.cloud.adb），
      # 这个目录是挂载进容器的，改完重启容器就生效
      - ./server/admin/conf:/app/config
```

`network_mode: host` 的两个副作用，compose 里已经处理好了：

- 容器里不能再用 compose 的服务名访问别的容器 → MySQL / Redis / xxl-job / MinIO
  全部改成走宿主机上已发布的端口（`127.0.0.1:3306` 等）；
- nginx 还在桥接网络里，`admin` 这个服务名解析不到了 →
  nginx 加 `extra_hosts: ["admin:host-gateway"]`，`proxy_pass http://admin:13200` 不用改。

### 方式 B：桥接网络 + 发布端口区间

容器不跟宿主机共享网络命名空间时，要把 ADB 端口区间发布到宿主机，
再让容器里的应用跟宿主机共用同一套 adb 服务（见「两套 adb 服务会互踢」一节）。

```yaml
services:
  admin:
    ports:
      - "8080:8080"
      # 云机 ADB 隧道：每台云机一个端口，发布到宿主机
      - "5555-6578:5555-6578"
    volumes:
      - ./server/admin/conf:/app/config
    environment:
      # 容器里的应用把 adb 命令发给宿主机那套 adb 服务
      CALLFANS_CLOUD_ADB_CLIENT_SERVER: host.docker.internal:5037
    extra_hosts:
      - "host.docker.internal:host-gateway"
```

端口区间要和 `callfans.cloud.adb.publish-port-count` 对得上：
区间是 `local-port` ~ `local-port + publish-port-count - 1`。

裸机部署（jar / systemd）没有容器边界，直接就是宿主机网络命名空间，
`0.0.0.0:端口` 天然可用。

## 两套 adb 服务会互踢

云机里的 `adbd` **只接一条 TCP 客户端连接**。容器里有一套 adb 服务（5037）、
宿主机上还有一套时，两套各连一次，云机只认一条，
另一条就一直是 `offline`（`adb devices` 里能看到）。

所以「容器部署 + 宿主机也要用 adb」的场景必须让两边共用一套 adb 服务：

- **host 网络**（方式 A）：容器里的 `127.0.0.1:5037` 就是宿主机那套，天然共用，不用配置；
- **桥接网络**（方式 B）：让容器里的应用把 adb 命令发给宿主机那套：

  1. 宿主机上的 adb 服务要监听所有网卡（默认只听 `127.0.0.1`，容器连不到）：

     ```bash
     adb kill-server
     adb -a -P 5037 nodaemon server    # 建议写成 systemd 常驻
     ss -lntp | grep 5037              # 应看到 0.0.0.0:5037
     ```

  2. 给容器加 host 解析和配置（见方式 B 的 compose 片段）：

     ```yaml
     extra_hosts:
       - "host.docker.internal:host-gateway"
     environment:
       CALLFANS_CLOUD_ADB_CLIENT_SERVER: host.docker.internal:5037
     ```

  3. 重建容器后，应用的所有 adb 命令都走宿主机这套服务，
     连接的仍是 `0.0.0.0:端口`（对宿主机可达），
     于是 `adb devices` 里就只有一条传输且是 `device`。

代价：adb 服务暴露在 `0.0.0.0`，局域网内能操作这批设备，只在可信内网使用。

> 只建通道模式下（默认），应用自己**不连**云机，这条互踢就只发生在
> 「RPA 用的那套 adb 服务」和「手工调试用的那套 adb 服务」之间。
> 应用每轮保活会把**本机** adb 上挂在自家隧道端口上的残留传输清掉
> （见「通道建好之后又被人连了怎么办」），所以手工调试那条不会把 RPA 一直顶成 offline。

## 只建通道模式（默认）

**云机里的 `adbd` 只接一条 ADB 传输。** 后端应用自己 `adb connect` 一次，
就把 RPA 正在用的那条传输顶掉了 —— 表现是 RPA 侧设备一直 `offline`、
通道每隔一分钟断一次。所以默认**应用只建通道，不碰云机的 ADB**：

| 应用原本会做的事 | 只建通道模式下 |
| --- | --- |
| `adb connect <地址>` 校验通道 | 不做。改成看通道自身的状态（本地监听还在、SSH 在线） |
| `adb shell getprop ...` 读机型/系统 | 不做 |
| `adb shell echo keepalive` 产生业务活动 | 不做（滑动续期自然推不动，通道到期前重建） |
| 通道建好后占用着那条传输 | 建好之后按「任务下发给 RPA 的那个 ip:端口」`adb disconnect` 一次，把传输让给 RPA；之后每轮保活再清一次本机 adb 上的残留传输 |
| 查云机已安装应用（`adb shell pm list packages`） | 改走云平台的脚本接口 `pm list packages -e -3` |
| 下发任务前 `adb connect <隧道地址:端口>` 校验一下 | 不做。连接由 RPA 自己发起，应用连一下就等于把 RPA 那条顶掉 |
| 下发任务前检查磁盘挂载（`adb shell ls <目录>`）、必要时重启 | 改走云平台的脚本接口（见下面「应用要操作云机时走开放平台脚本接口」） |
| 发帖任务推素材（`adb push` + `am broadcast` 刷媒体索引） | 云机改走云平台的文件推送接口，索引刷新改走脚本接口（见 [云机文件推送说明](云机文件推送说明.md)） |

开关：`callfans.cloud.adb.channel-only`（默认 `true`），
compose 里是 `CALLFANS_CLOUD_ADB_CHANNEL_ONLY`，也可以在挂载进容器的
`conf/application.yml` 里写 `channel-only: ${CLOUD_ADB_CHANNEL_ONLY:true}`。

关掉它（`false`）就回到老行为：应用自己连云机、做校验、产生业务活动。
只有在**没有 RPA 同时用这批云机**、或者需要应用自己跑 adb 指令时才关。

> 只建通道模式下，应用里唯一还会碰 adb 的是**通道建好后的那次 `adb disconnect`**
> —— 它是必要的：把本机 adb 服务里可能残留的那条传输断掉，
> 保证 RPA 连进来时云机那条唯一的传输是干净的。
>
> 断开的地址就是**任务下发给 RPA 时用的那个 ip 和端口**：
> 默认（`task-execute-ip` 留空）就是**隧道对外公布的地址** + 这台云机的隧道端口，
> 例如 `172.25.0.30:6155` —— 跟 `CloudDeviceRpaAddressResolver` 拼 RPA 地址的口径完全一致，
> 断的正是 RPA 待会儿要连的那个地址。
> 顺带也把「本地监听地址」（`127.0.0.1:端口`）断一次，
> 因为 adb 服务里记的是客户端实际连过的那个地址。

### 通道建好之后又被人连了怎么办

通道建好时断开一次**只是起点**：之后任何人在这台机器上
`adb connect <公布的地址:端口>`（或者别的工具连上去），
本机 adb 服务里就又挂了一条传输，重新占住云机唯一的那个名额，
RPA 那边再连就一直是 `offline`（`adb connect` 甚至会回 `already connected`，
因为这条传输已经登记过了）。

所以只建通道模式下，**每轮保活（默认 60 秒）都会扫一遍本机 adb 的设备列表**，
把落在自家云机隧道端口上的传输全部断掉，断的时候日志里会打一条 WARN：

```
本机 adb 服务上挂着连云机隧道端口的传输 [172.25.0.30:6155]，已断开：云机的 adbd 只接一条连接，
它占着名额的话 RPA 那边连云机只会一直 offline
```

这个清理只针对**自家隧道占用的端口**，别的设备一概不动；
开关是 `callfans.cloud.adb.clear-local-adb-transport`（默认 `true`）。

> ⚠️ **例外：如果 RPA 和后端在同一台机器上、并且共用同一套 adb 服务**
> （比如 compose 里 RPA 也是 host 网络、用的就是 5037），
> 那 RPA 自己那条「正在用」的传输也在同一份设备列表里，
> 每轮保活都会把它断掉 —— 这种部署把开关关掉：
> `CLOUD_ADB_CLEAR_LOCAL_ADB_TRANSPORT=false`。
> RPA 在**另一台机器**（自带 adb 服务）时不受影响，这也是默认部署形态。

> 想手工确认的话，在部署后端的那台服务器上：
> `adb devices -l` 里出现「公布的地址:隧道端口」这一条，就是它占着名额，
> `adb disconnect <地址>` 断掉即可（RPA 那边立刻能连上）。

## 不想改部署？手工建一条隧道（平台 Linux 那套）

平台的控制台「连接云机 ADB → Linux」页给的就是这个流程，
在服务器上直接跑也行，**不依赖应用**，适合先验证网络通不通：

```bash
# 1. 建 SSH 隧道（命令从平台控制台复制，0.0.0.0:5555 不用改）
mkdir -p -m 700 "$HOME/.ssh" && { ssh -S "$HOME/.ssh/manage-adb_xxx.sock" -O check -p '19089' \
  "adb_xxx@region-qin.izuanKe.com" >/dev/null 2>&1 || \
  ssh -fNT -M -S "$HOME/.ssh/manage-adb_xxx.sock" \
    -o PreferredAuthentications=password -o PubkeyAuthentication=no -o BatchMode=no \
    -o NumberOfPasswordPrompts=1 -o ControlPersist=no -o ExitOnForwardFailure=yes \
    -o StrictHostKeyChecking=accept-new \
    -L 0.0.0.0:5555:adb.target:4444 -p '19089' "adb_xxx@region-qin.izuanKe.com"; }

# 2. 连 ADB
adb start-server
adb connect 0.0.0.0:5555
adb devices
```

要点：

- 平台给的命令绑的就是 `0.0.0.0:5555`，跟应用现在用的地址一个口径，直接用；
  `adb.target:4444` 是网关侧的转发目标，不要改；
- 密码在控制台页面上（`本次密码`），交互式输入一次即可，不需要 sshpass；
- 隧道是后台进程（`-fNT`），关掉终端不影响它；要彻底断开执行 `ssh -O exit`；
- **手工隧道和应用隧道不要同时连同一台云机**：平台一个云机同时只允许一条通道生效，
  而且手机里的 adbd 也只接一条 TCP 客户端连接，两边会互相踢。

## 并发额度

平台的 ADB 并发额度**不是整个租户一份，而是每张板卡一份**：

- 实测一块开数 4 的板卡（`B6AUNQXQYQMI`）上已经有 3 条通道时，还能再建 2 条，
  第 6 条被平台拒绝：`ADB 并发额度已用完`。
- 板卡之间互不影响：板卡 A 占满了，板卡 B 照样能建。
- 所以**板卡越多，能同时连的云机越多**：总额度 ≈ 板卡数 × 每板开数。

控制台页面上还有一层**租户级**并发（页面顶部的「租户并发 5/5」），
待连接、等待重连的会话都算在里面。额度满了新会话就建不出来，
表现为「隧道一直建不起来」——先把控制台里没用的会话中断掉。

### 一台云机只建一次连接

平台上一个云机**同时只允许一条通道生效**，同一台云机挂着好几条会话时，
除最新那条外都是占着并发额度的废会话。3 台云机各建两条就是 6 条，
超过租户上限 5 条 → 平台直接返回 `ADB 并发额度已用完`，
而且两条通道在云机里互相顶，ADB 一会儿在线一会儿 offline。

现在的处理是：

- **建之前先复用**：应用自己没有会话、但平台上已经有这台云机的会话时
  （应用重启前留下的、或者另一个实例刚建过），
  直接重签那份会话的凭据接着用，**不再新建会话**；
- **建之后清干净**：拿到自己的会话后，把同云机的其它**废**会话作废
  （传输离线、且过了宽限期的），保证这台云机只占一条并发额度；
- **不拆别人的台**：同云机的其它会话如果**传输在线**（别的实例正用着）
  或者**刚建好、还在宽限期内**（对方正在握手），一律不动 ——
  作废它们就是拆别人的通道，双方会互相打断、每隔一分钟重建一次，
  本地端口跟着被关，adb 一直报 `Connection refused`；
- **别人正在建立时先等等**：别的实例刚建好会话、还没完成 ADB 握手时，
  本实例这一轮既不接管也不新建会话，等它的结果；
- **握手没成功就让位**：自己的会话握手超时、而平台上的另一条会话已经连上时，
  作废自己的会话把这台云机让给对方（见下面的 `handshake-timeout-ms`）；
- **定期巡检**：保活时顺带查一次（默认 5 分钟一次），
  别的实例又建了重复会话的话及时清掉；
- **建失败就作废**：通道没建起来（SSH 连不上、认证被拒）时，
  立刻调平台的接口把这条会话中断 + 取消，把并发额度还回去，下次重新建一条新的。
  留着一条建不出来的会话只会白占额度，额度满了连正常设备都建不上通道。
  唯一的例外是**本地端口被占用**（本机问题，平台会话本身是好的）——这时保留会话，下次直接重连；
- **刚作废的不复用**：作废请求发出去后平台状态不会立刻变，
  这段时间内被作废的会话不会再被复用（`revoked-session-grace-ms`）；
- **幂等标识用完就换**：平台的幂等标识重复提交时不会新建会话，
  而是把同标识的那一条**原样返回**。失败重试时上一条会话已经被我们作废了，
  重放回来的会话既没有密码（平台只保存摘要）、重签凭据还会被平台以
  `409 ADB 状态或执行版本冲突` 拒掉 —— 表现就是建立记录表里连着几行「建立异常」。
  所以每作废一条会话就换一个幂等标识，撞上 409 时也会换一个标识重新申请一次。

日志里能直接看出来：

```
云机[P6B2YQ5QSQLC]平台上已有可用的 ADB 会话[23315846529024]，直接复用，不再新建会话
云机[P6B2YQ5QSQLC]存在多余的 ADB 会话[233250488832000]，已作废，保证一台云机只占一条并发额度
```

应用侧按板卡分组统计已占用的通道数（`CloudPhoneQueryItem.boardCode`，就是设备列表里返回的「板卡编号」）：

- 每块板卡的额度取它的**开数**（这张板卡能同时容纳几台云机，一台云机一条通道，刚好够用）；
- 开数拿不到时退回配置 `callfans.cloud.adb.max-concurrent-per-board`（默认 4）。

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `callfans.cloud.adb.max-concurrent-per-board` | `4` | 单张板卡上允许同时存在的通道数。板卡开数已知时以开数为准 |
| `callfans.cloud.adb.max-concurrent-total` | `0` | 全部板卡加起来的上限，`0` 表示不限制（单板额度已由平台把着） |
| `callfans.cloud.adb.board-quota-refresh-interval-ms` | `600000` | 板卡开数的刷新间隔 |

### 建立异常：409「ADB 状态或执行版本冲突」

建立记录表（`mobile_cloud_adb_tunnel_log`）里出现这一条时，
`session_id` 是空的、错误是 `HTTP 状态码 409：{"code":409604801,"message":"ADB 状态或执行版本冲突"}`：

```
云平台接口调用失败，HTTP 状态码 409：{"code":409604801,"message":"ADB 状态或执行版本冲突"}
```

它和「额度被占满」（`code=409604803`，`ADB 并发额度已用完`）是两回事，
**也不是云机上还挂着别的会话**（实测：同一台云机已有活动会话时照样能再建一条）。
真正的原因是**幂等标识重复了**：

1. 上一轮建通道失败，我们把那条会话中断 + 取消了；
2. 但重试时用的还是同一个幂等标识 —— 平台按幂等语义把那条**已作废**的会话原样返回，
   密码不重发（平台只保存摘要）；
3. 于是只能重签凭据，对已作废的会话重签必然被平台拒掉，就是这个 409。

现在的处理：**每作废一条会话就换一个幂等标识**；万一还是撞上这个 409，
就换一个标识重新申请一条新会话（只重试一次），而不是把 409 直接抛出去、
让这台云机一轮接一轮地卡在「建立异常」上。

日志里能看出来：

```
云机[P6B2YQ5QSQLC]旧会话[23645321691137]重签凭据失败（...HTTP 状态码 409...），换一个幂等标识重新申请一条新会话
```

### 额度被占满时怎么办

额度被残留会话占满时，平台对新建会话一律返回
`HTTP 409 ADB 并发额度已用完`（`code=409604803`），表现是「怎么重试都连不上」。

现在的处理是**两级**：

1. **应用自愈**：建会话收到 409 时，先把没人使用的残留会话回收掉（释放额度）再重试一次。
   回收规则跟保活清理一致 —— 传输在线的（别的实例正用着）不动、刚创建不久的不动，
   其余（离线且超过宽限期）才作废。回收不到任何会话时会把原始 409 抛出来，
   并在日志里提示去控制台清理或检查是否重复部署。
2. **手动查询/回收**（不需要等保活撞上 409）：

   ```bash
   # 看当前租户所有 ADB 会话：谁占着额度、哪几条可以回收
   curl -s "http://<管理端>:13200/social/device/cloud/adb/sessions" | jq .
   curl -s "http://<管理端>:13200/social/device/cloud/adb/sessions?phoneCode=P6B2YQ5QSQLC" | jq .

   # 一键回收没人用的残留会话，释放额度
   curl -s -X POST "http://<管理端>:13200/social/device/cloud/adb/sessions/cleanup" | jq .
   ```

   返回的会话里 `occupyingQuota=true` 表示还占着额度，`reclaimable=true` 表示
   传输离线、没人使用、可以安全回收。

## 隧道建立记录表为什么频繁落库

`mobile_cloud_adb_tunnel_log` 是「**每建一次平台会话落一行**」的诊断表。
保活任务每 60 秒跑一轮，只要判定要重建会话就会新增一行，
所以表里的行数增长得快，通常说明通道在反复重建。

两个已经处理掉的原因：

- **每轮都被判成要重建**：平台要等 ADB 第一次连上之后才下发「通道截止时间」，
  没连上时它是空的；早先把这个空值当成重建理由，结果云机还没连上 ADB 时
  每轮保活都重建一次（本地端口被反复关闭，`adb connect` 一直 `Connection refused`，
  额度也被白白消耗掉）。现在首连期限内不再重建。
- **每次建立都发两次请求**：申请平台上限时长被租户策略拒绝后要降级重试，
  等于每次建立会话发两次请求、多落一行。现在记住了「上限已经被拒过」，
  下一轮直接用配置时长，不再重复试。

另外加了失败去重：同一台云机、同一个失败原因在
`callfans.cloud.adb.failure-log-dedup-ms`（默认 60 秒）内只落一行，
避免保活每分钟失败一次就把表刷爆。

## 一条连接超时，不会掐断别的连接（2026-11 修）

平台网关打开 `direct-tcpip` 通道不是瞬间完成的：它要现连云机里的 adbd，
实测要 1~3 秒。这段等待期间，**SSH 会话是所有 ADB 客户端共享的**。
早先的实现只等 800 毫秒，等于**每一次**客户端连接都会超时，
超时后还会作废整条 SSH 会话 —— 结果就是：

> RPA A 正在传数据（一个会话跑了 96 秒、传了 4.5MB），
> RPA B 这时连进来 → B 的通道没在 800ms 内建好 → 整条 SSH 会话被作废
> → A 的传输被硬生生掐断 → RPA A 那边 adb 变成 `offline`。

现在的行为：

- 通道打开的等待时间放宽到 **3 秒**（重试再等 3 秒），平台正常情况下第一次就打开；
- 第一次没打开时，**只断自己这一条通道，不动共享的 SSH 会话**；
  只有会话本身确实断了，才作废它让下一次重试重建；
- 作废会话时会打一条 WARN，说明「当前还有几条客户端连接在转发，它们会一起断掉」，
  方便回头查是谁把谁带下去的。

日志里会看到这样一行（正常现象，不影响其它连接）：

```
ADB 本地转发[6155] SSH 通道 3000 毫秒内没建立（closed=false），只断开本条通道，
不动共享的 SSH 会话（当前在途连接 2 条）
```

## 重建失败会退避，不会每分钟重试一次

保活每 60 秒跑一轮。建会话失败时隧道必须置成 `FAILED`，
下一轮才会走退避（默认 5 分钟），而不是立刻再重建一次。
之前失败后状态还留在 `ACTIVE`，保活每分钟就重建一次：
每次重建都会关掉本地监听端口、打断正在跑的客户端连接，还白烧平台的接口调用。

## 自己的遗留会话可以接管，不用等它自己过期

平台视图里「传输在线 + 已经握过手」的会话，光看平台是分不出
「别的实例正在用」还是「本实例上次留下的」。之前一律按「别的实例在用」处理，
本实例就被锁死了：日志每分钟刷一次「正被其它实例使用，本实例不接管」，
而这个会话其实正是自己上次建的。

现在按归属租约（Redis 锁）区分：

- 归属在本实例手上 → 尝试重签凭据接管这条会话，接管不了才报「正被其它实例使用」；
- 归属在别的实例 → 不接管，不拆台。

接管时**不会**去作废其它会话，避免把别人正在用的通道顶掉。

## 多实例部署（重要）

平台的 ADB 会话是**按云机编号**算的：同一台云机同时只能有一条通道生效。
两个应用实例同时保活同一批云机时，会出现这个循环：

```
实例A 建会话 → 实例B 建会话前把 A 的会话作废（清理「残留会话」）
实例B 建会话 → 实例A 建会话前把 B 的会话作废
```

结果是双方的隧道每隔一分钟被对方打断一次，**ADB 时好时坏、永远连不上**，
板卡的并发额度还被占满（新会话申请被平台以 `ADB 并发额度已用完` 拒绝）。

现在的处理方式：

| 机制 | 作用 | 配置 |
| --- | --- | --- |
| 归属租约 | 同一台云机只由一个实例维护。抢不到租约的实例这一轮直接跳过这台云机，不会去作废别人的会话 | `callfans.cloud.adb.owner-lease-ms`（默认 180000） |
| 清理宽限期 | 只清理「传输离线 + 超过宽限期」的会话。别人正在用（传输在线）或刚建好（还在握手）的会话一律不动 | `callfans.cloud.adb.cleanup-grace-ms`（默认 120000） |
| 不拆台 | 去重时不会作废传输在线、刚建好的会话；别的实例正在建立时本实例先等等 | 同上两条 |
| 启动后再建 | 等到应用**完全启动**（`ApplicationReadyEvent`）才开始建隧道，不会半启动状态就占用平台额度 | `callfans.cloud.adb.keep-alive-initial-delay-ms` |
| 错峰 | 多实例同时启动时，首轮保活按实例随机错开（最多 15 秒），避免同一秒一起去建会话 | `callfans.cloud.adb.keep-alive-stagger-ms` |

> **归属租约依赖 Redis，而且两个实例的 Redis 必须是同一个。**
> 常见坑：容器用 `network_mode: host` 时，compose 里的服务名（如 `redis`）解析不了，
> `SPRING_DATA_REDIS_HOST: redis` 会连不上 → 归属租约失效（Redis 不可用时是「放行」）
> → 两个实例又都开始抢同一批云机。
> host 网络下要写成宿主机上已发布的地址（`127.0.0.1:6379` 或 `172.25.1.217:6379`）。
>
> 不想让某个实例管云机，最省事的是把**挂载进容器的那份配置**
> `deploy/server/<服务>/conf/application.yml` 里的
> `callfans.cloud.adb.keep-alive-job-enabled` 改成 `false`，重启容器即可
> —— 这个实例就完全不跑通道保活任务（不建通道、不续期、不校验），
> 平台上的 ADB 并发额度也不会被它占。
> （也可以给容器传 `CLOUD_ADB_KEEP_ALIVE_JOB_ENABLED=false`，效果一样。）
> 只是不让它「主动建通道」的话，用 `CALLFANS_CLOUD_ADB_AUTO_ENSURE=false`
> （或 `CALLFANS_CLOUD_ADB_ENABLED=false`）也行，但保活任务本身还在跑。

**归属租约依赖 Redis**：多个实例必须**共用同一个 Redis** 才能自动选主。
不共用的话两个实例各管各的，平台额度会被互相占掉，仍然可能建不出新会话 ——
这种情况只能**只部署一个实例**（把另一个停掉），或者让它们共用同一个 Redis。

日志里能直接看出来是不是撞上了：

```
云机[P6B2YQ5QSQLC]检测到其它实例正在使用的 ADB 会话[23284447971280]（传输在线），本实例不会作废它……
云机[P6B2YQ5QSQLC]的 ADB 隧道由另一个应用实例[social-cs/123/9f3a1c2b]维护，本实例不接管
```

## 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `callfans.cloud.adb.keep-alive-job-enabled` | `false` | **云机 ADB 通道保活任务的总开关**。关闭时这个实例完全不碰云机 ADB：不建通道、不续期、不做可用性校验，也不占平台的 ADB 并发额度。多实例部署时只让「管云机」的那个实例打开 |
| `callfans.cloud.adb.channel-only` | `true` | **只建通道**。打开时应用不 `adb connect` 云机、不对云机跑任何 adb 指令，通道建好之后只 `adb disconnect` 一次。关掉就回到老行为（应用自己连云机、校验、产生业务活动） |
| `callfans.cloud.adb.task-execute-ip` | 空 | RPA 拨号用的执行机 IP（隧道建在哪台机器上）。**留空 = 直接用隧道对外公布的地址**，推荐这样：公布给谁的地址就是 RPA 连的地址，不会两边配串。只有隧道前面还有 NAT、对外公布的地址 RPA 拨不通时才填 |
| `callfans.cloud.adb.clear-local-adb-transport` | `true` | 是否每轮保活都清掉本机 adb 服务里挂在云机隧道端口上的残留传输。云机的 adbd 只接一条连接，本机残留一条（有人手工 `adb connect` 过）RPA 那边就会一直 offline。只在只建通道模式下生效。**RPA 与后端共用同一套 adb 服务（同一台机器）时要关掉** |
| `callfans.cloud.adb.local-address-mode` | `publish` | 本地地址方案。`publish`=每台云机一个端口、对外公布「服务器地址:端口」 |
| `callfans.cloud.adb.publish-host` | `0.0.0.0` | `publish` 方案下对外公布的地址。`0.0.0.0` 表示监听所有网卡，实际公布、下发给 RPA 的是本机探测到的 IP；要让局域网里别的机器连就改成具体 IP |
| `callfans.cloud.adb.bind-address` | `0.0.0.0` | `publish` 方案下隧道在本机 bind 的地址。桥接网络必须 `0.0.0.0`；host 网络下 RPA 要从别的机器连，也得 `0.0.0.0` |
| `callfans.cloud.adb.publish-port-count` | `20` | `publish` 方案下本地监听端口数量，区间是 `local-port` 起算 |
| `callfans.cloud.adb.local-port` | `5555` | 端口起点 |
| `callfans.cloud.adb.client-server` | 空 | 应用执行 adb 命令时用的 adb 服务（`host:port`）。填了就把命令发给那套服务，用于容器与宿主机共用一套 adb 服务 |
| `callfans.cloud.adb.failure-log-dedup-ms` | `60000` | 同一个失败原因在多长时间内不重复落库（`mobile_cloud_adb_tunnel_log`） |
| `callfans.cloud.adb.revoked-session-grace-ms` | `120000` | 刚作废的会话在多长时间内不再被复用 |
| `callfans.cloud.adb.dedup-check-interval-ms` | `300000` | 同云机会话去重的巡检间隔 |
| `callfans.cloud.adb.cleanup-grace-ms` | `120000` | 残留会话清理的宽限期。传输在线、或者还在这个宽限期内（刚建好）的会话一律不动 |
| `callfans.cloud.adb.owner-lease-ms` | `120000` | 跨实例归属租约的有效期，要大于保活周期 |
| `callfans.cloud.adb.handshake-timeout-ms` | `120000` | 自己的会话握手一直没成功、而别的会话已经连上时，握手等多久就把云机让给对方 |
| `callfans.cloud.adb.keep-alive-interval-ms` | `60000` | 保活周期 |
| `callfans.cloud.adb.keep-alive-initial-delay-ms` | `30000` | 保活任务的首次执行延迟（真正开始建隧道还要等应用完全启动） |
| `callfans.cloud.adb.keep-alive-stagger-ms` | `15000` | 多实例错峰上限：首轮保活按实例随机错开的时间 |
| `callfans.cloud.adb.ssh-keep-alive-ms` | `0` | SSH server-alive 间隔，**默认关闭**。平台网关不回应 JSch 的 keepalive 全局请求时，开启会让 JSch 累计「无应答」并在约 90 秒（30s × 3）后主动断开。本地端口和 SSH 会话已解耦（见「地址是怎么来的」），SSH 断了下个客户端连进来会自动重连，断链检测交给保活任务即可 |
| `callfans.cloud.adb.session-ready-timeout-ms` | `20000` | 建会话后等平台把目标端打通（控制状态从「准备中」变成「可连接」）的最长时间。等不到这轮就不连网关（不连就不会 Auth fail，也不会把还在准备的会话作废），下一轮继续等 |
| `callfans.cloud.adb.session-terminate-timeout-ms` | `60000` | 作废旧会话后等平台给出「已关闭确认」（控制状态 3）的最长时间。云机还没停止处理旧通道时**不能**建新会话，否则新会话一直停在「准备中」、SSH 认证失败；等不到这轮就不建，下一轮继续等 |

上面这些配置**都不在 compose 里**，统一放在**挂载进容器的那份** `conf/application.yml`
的 `callfans.cloud.adb` 下（`deploy/server/admin/conf/application.yml`、
`deploy/server/social/conf/application.yml`）：

```yaml
callfans:
  cloud:
    adb:
      # 只有打开它的实例才会建立/维护云机 ADB 通道
      keep-alive-job-enabled: ${CLOUD_ADB_KEEP_ALIVE_JOB_ENABLED:true}
      # 只建通道：应用不 adb connect 云机、也不对云机跑任何 adb 指令
      channel-only: ${CLOUD_ADB_CHANNEL_ONLY:true}
      # 执行机 IP：留空 = 下发给 RPA 的地址就用对外公布的地址
      task-execute-ip: ${CLOUD_ADB_TASK_EXECUTE_IP:}
      # 定期清掉本机 adb 上挂在云机隧道端口上的残留传输（否则 RPA 一直 offline）
      clear-local-adb-transport: ${CLOUD_ADB_CLEAR_LOCAL_ADB_TRANSPORT:true}
      # 通道地址：每台云机一个端口，监听 0.0.0.0
      local-address-mode: ${CLOUD_ADB_LOCAL_ADDRESS_MODE:publish}
      publish-host: ${CLOUD_ADB_PUBLISH_HOST:0.0.0.0}
      bind-address: ${CLOUD_ADB_BIND_ADDRESS:0.0.0.0}
      local-port: ${CLOUD_ADB_LOCAL_PORT:5555}
      publish-port-count: ${CLOUD_ADB_PUBLISH_PORT_COUNT:1024}
      max-concurrent-per-board: ${CLOUD_ADB_MAX_CONCURRENT_PER_BOARD:4}
```

每一项都写成 `${环境变量:默认值}`，要改就在容器里传同名环境变量
（`CLOUD_ADB_CHANNEL_ONLY=false` 等），或者直接改这个 yml。
这个目录是挂载进容器的（`./server/admin/conf:/app/config`），
改完重启容器即可生效 —— 不用重新打镜像、不用发版。

## 为什么不能直接连云机的 IP

云机跑在平台容器里，`10.128.58.14` 这类是**平台内网的容器 IP**，
业务服务器没有路由过去，直连必然是 `failed to connect ... Connection timed out`。

要用这个 IP，就得先把它挂到**本机**的回环网卡上
（`sudo ip addr add 10.128.58.14/32 dev lo`），再让隧道直接监听它 ——
这就是老的 `device-ip` 方案。现在不这么干了：地址跨重启、跨机器都不稳，
统一改成 `0.0.0.0:端口`，跟开放平台控制台给的用法完全一致。

## 下发任务给 RPA 的地址

**实体设备**：下发任务给 RPA 的地址是 `device_ip:5555`。

- 任务表（`social_system_task.device_ip`、`social_dispatch_job_task.device_ip`）记的是设备 IP；
- 下发给 RPA 的 `phones_run`、板卡设备列表 `phones` 也是 `device_ip:5555`。

**云机**：走的是**隧道地址** ——「隧道对外公布的地址 + 这台云机的隧道端口」，
由 `CloudDeviceRpaAddressResolver` 拼出来：

```
默认（task-execute-ip 留空）：mobile_cloud_adb_tunnel_log.local_address 的地址 + 端口
→ 172.25.0.30:6155

显式配了 task-execute-ip 时：task-execute-ip + ":" + mobile_cloud_adb_tunnel_log.local_address 的端口
→ 172.25.0.30:6155
```

两种写法算出来的地址必须跟**通道对外公布的地址**一致，
不然 RPA 连的不是公布给别人的那条通道（或者压根连不上）。
默认留空就是为了让这一个地址只有一个来源。

云机自己的 `device_ip` 是平台内网地址（`10.128.x.x`），RPA 路由不到，
所以任务里给 RPA 的地址必须换成隧道地址；任务表 / 日志表仍然落设备自身的 `device_ip`。

> 这个地址也是**通道建好之后应用 `adb disconnect` 的那个地址**（见「只建通道模式」一节），
> 两边口径必须一致：断的正是 RPA 要连的那个。

## 矩阵里的「ADB 未连通」

矩阵的 ADB 探测对**实体设备**探 `device_ip:5555`。
**云机不参与探测**：探测要 `adb connect`，而云机的 `adbd` 只接一条传输，
这一 connect 就把 RPA 正在用的那条顶掉了（对方一直 `offline`）。
云机的可用性改用 `conn_ip` 近似：通道建好时后端会把对外地址写回设备行，
`conn_ip` 有值就说明通道是通的；`conn_ip` 为空 → 判定未连通，符合预期。

## 云机的「查已安装应用」

MCC 查云机上装了什么应用（`/mcc/api/app/record/page`）**不查 adb**，
只建通道模式下改走云平台的脚本接口：

```
pm list packages -e -3
```

平台在云机里执行完把输出回传，后端解析成包名列表。
这条路完全不碰 ADB 传输，不影响 RPA 用着的那条通道。

## 应用要操作云机时走开放平台脚本接口

只建通道模式下，应用要在云机上做点什么（查文件、看应用、重启……），
**不要用本地 adb 连隧道端口**，改用平台的脚本接口：

```
POST /open-api/phone/script      # 提交脚本任务
GET  /open-api/task/info          # 轮询任务终态
```

它是**以 root 身份在云机里跑原生 sh**，跟 ADB 传输完全无关：
云机自带的 `am` / `pm` / `dumpsys` / `input` / `screencap` / `reboot` 都能直接用，
所以常见的设备控制动作都能用脚本替代 adb。

后端已经封装好了：

| 入口 | 说明 |
| --- | --- |
| `CloudPhoneScriptService.execute(deviceIds, script, timeoutMs)` | 跑一段脚本，返回每台云机的执行结果（退出码 + 输出） |
| `CloudPhoneShellService.execScript(deviceId, script, timeoutMs)` | 上面那个的容错版本，异常不往外抛 |
| `CloudPhoneShellService.diskExists(deviceId, path)` | 判断云机里的目录还在不在（磁盘挂载有没有失效） |
| `CloudPhoneShellService.reboot(deviceId)` | 重启云机 |
| `CloudPhoneShellService.createDir(deviceId, dirPath)` | 在云机里建目录（目录名允许中文） |
| `CloudPhoneShellService.applyFileTimesAndRefreshIndex(deviceId, fileTimes, scanDir)` | 设置文件修改时间 + 刷媒体索引，一次脚本搞定（发帖素材用） |

写脚本时注意平台用镜像自带的 `sh`，**不会自动 `set -e`**，
所以要逐步判断退出码（`CloudPhoneAlbumScreenshotService` 是现成的样板）；
拼进脚本的路径要先过白名单（只允许绝对路径 + 字母数字和 `. _ -`），
否则就是命令注入。

> 脚本接口是异步任务 + 轮询终态（默认 3 秒一轮），比本地 adb 慢几秒。
> 这些操作都是低频的（查应用、查目录、重启），慢一点无所谓；
> **高频、要求低延迟**的动作还是要走 RPA。
>
> 另外有个坑：只建通道模式下应用一旦自己 `adb connect` 那个隧道端口，
> 就会跟 RPA 抢云机仅有的那条 ADB 传输，RPA 侧设备立刻变 `offline`、
> Appium 报「找不到设备」。新加调用点时先过一下
> `CloudPhoneLocalAdbGuard.localAdbForbidden(device)` 判定。

## 连不上时怎么查

1. **隧道有没有建起来**：`mobile_cloud_adb_tunnel_log` 里查这台云机的记录，
   看 `build_reason`、`adb_usable`、`error_msg`、`channel_expires_at`。
   `build_reason` 一直是 `KEEP_ALIVE`、`adb_usable` 在 0/1 之间来回跳 → 说明隧道在不停重建，
   多半是撞上了「多实例部署」（见上一节）。
2. **地址对不对**：同一张表的 `local_address`，或 `mobile_device.conn_ip` / `conn_port`。
   现在应该是「本机 IP + 一个端口」（5555 ~ 6578 区间内）——
   `publish-host` 配成 `0.0.0.0` 时实际公布的是探测到的本机 IP（`0.0.0.0` 自己拨不通）。
   老地址（`172.19.0.2:5746`、`10.128.x.x:5555`、`127.0.0.1:端口` 之类）是老方案留下的，
   改方案之后会被重新回写。
3. **端口通不通**：宿主机上 `ss -lntp | grep 5555` 能看到 `LISTEN 0.0.0.0:5555` 即可。
   容器是 host 网络时，宿主机和容器看到的是同一份监听表；
   桥接网络 + 发布端口时，宿主机上能看到的是 docker-proxy 的监听。
4. **`Connection refused`**：本机没有进程监听这个地址 —— 隧道还没建起来，
   或者正处在「重建」的那几秒。看日志里有没有「重新建立通道」。
   之前每分钟必重建一次，是因为「首次连接期限内、通道截止时间还没下发」被误判成需要重建，
   现在这个逻辑已经修掉。
   - **`failed to connect to 0.0.0.0:<端口>`（没有 `Connection refused`）**：
     这是另一种情况 —— 本地端口收到了连接，但隧道后面没有 ADB 响应（adb 等 10 秒超时，
     `adb devices` 里会留一条 `offline`）。看应用日志里「ADB 本地转发[<端口>]」那几行：
     - 「SSH 通道已建立」+ 连接结束时「上行 N 字节，下行 0 字节」→ 网关接受了通道、
       adb 的握手包也发进去了，但云机 adbd / 平台目标端没回 —— 查云机是否运行、
       云机里的 ADB 服务是否正常（必要时在平台控制台重启云机 / 重新建会话）；
     - 「SSH 通道没建立 / 重连 SSH 后通道仍没建立」→ 网关拒绝或没确认通道，
       查会话状态（控制状态是否「可连接」、会话是否已被中断 / 过期）。
     - 「SSH 通道 3000 毫秒内没建立……只断开本条通道，不动共享的 SSH 会话」
       → 这一条连接自己没打开通道，**不会**影响其它正在传的连接；
       反复出现说明云机里的 adbd 或平台目标端有问题（网关要现连云机，
       云机没响应就一直开不出来），查云机是否在运行。
5. **设备 offline**：adb 服务起来了但设备不在线，先 `adb disconnect <地址>` 再 `adb connect <地址>`。
   服务端现在也会自动做这件事：探测到设备状态不是 `device` 时，先断开再重连一次
   （adb 服务对同一个地址只保留一条传输，隧道重建后旧传输还在、状态是 offline，
   直接 `adb connect` 是连不回来的）。
6. **通道过期 / 需要重连**：平台侧的通道最长 8 小时。
   - 控制台里会话状态显示「等待重连」，说明这条会话的 SSH 隧道掉过、现在没有客户端连着；
     会话本身通常还有效（状态仍是「连接中」，通道截止前都能重连）。
     **平台网关在 ADB 客户端断开之后就会主动断掉 SSH**，所以本地 `adb disconnect`
     （只建通道模式下，通道建好之后应用会做一次）之后马上看到「等待重连」是正常现象，
     不是隧道坏了。
   - 本地端口不随 SSH 会话消失：下一个客户端连进来时按需重连 SSH 再转发，
     不新建平台会话、不白占并发额度；只有认证被拒才会作废旧会话重建。
   - 保活任务每轮会发一个 SSH_MSG_IGNORE 保活包，防止空闲连接被 NAT / 防火墙静默回收，
     写失败就按断链处理。
   - 本地端口在、按需重连后 ADB 校验仍不通过时，也只重建 SSH（不关本地端口，
     避免外部 adb 撞上 `Connection refused`）。
   - 重建 / 作废时会等平台给出「已关闭确认」（控制状态 3）再申请新会话，
     避免新会话一直停在「准备中」。
7. **额度被占满**：日志里出现 `ADB 并发额度已用完`，
   说明这台云机上还有别的会话占着板卡额度 —— 先查是不是多实例部署，
   再看控制台的租户并发是不是满了。
8. **`adb devices` 显示 offline**（或者 RPA 那边一直 offline）：adb 服务里登记了这个地址
   （`adb connect` 回 `already connected`），但 ADB 握手没完成。常见原因：
   - **本机 adb 服务上残留着一条占名额的传输**（最常见）：
     云机的 adbd 只接一条连接，本机 adb 上只要挂着一条连到隧道端口的传输
     （有人手工 `adb connect` 过、或者别的工具连过），云机的名额就被占住了，
     RPA 那边再连就是握手超时被判成 `offline`。
     在部署后端的那台服务器上 `adb devices -l` 能看到那条传输，
     `adb disconnect <地址>` 断掉之后 RPA 立刻就能连上。
     只建通道模式下应用每轮保活会自动清一次（日志里会打「已断开」的 WARN），
     手工断过之后不用管；
   - 隧道刚重建过，adb 服务里还留着上一条传输 —— `adb disconnect <地址>` 再 `adb connect <地址>`；
   - **同一台云机挂着两条会话**，两条通道在云机里互相顶，ADB 只能连上一条 ——
     控制台的会话列表里这台云机应该只有一条，多余的那条要中断掉；
   - **两套 adb 服务在抢**（容器一套、宿主机一套）—— 见「两套 adb 服务会互踢」一节；
   - 桥接网络下端口没发布到宿主机 —— 宿主机连的根本不是隧道。

   应用自己也是用对外公布的地址（`ip:端口`）连云机的，
   所以 host 网络下应用与宿主机共用同一个 adb 服务（5037），
   应用做的 disconnect/connect 你在宿主机上能直接看到。
   （只建通道模式下，应用不 connect，只在通道建好时以及每轮保活时 disconnect。）
