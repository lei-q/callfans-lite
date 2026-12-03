# Redis 兼容进程验证（spike）

目的：验证「内置 Redis 兼容进程」能承载 backend 现有用法（PLAN §4.2.10、阶段 1）。
运行：`./run.sh`（会执行 embedded-redis 1.4.4 jar 里的第三方二进制；脚本里有说明与哈希）。

## 结果（2026-11-26，macOS arm64 主机，经 Rosetta 运行 darwin-amd64 构建）
- **17 项全部通过**：
  - Spring Data Redis（Lettuce）：string / list / hash / set / zset、`scan(count)`、`keys`、过期、pub/sub；
  - backend 的 4 段真实 Lua（限流、令牌桶、解锁、定长列表）；令牌桶用同算法 Java 参考实现逐次比对 30 次；
  - Redisson 3.26.1：bucket、锁互斥、阻塞等待被 unlock 唤醒（812ms）、看门狗续期（持有 8s 不丢）、leaseTime 到期释放、topic 跨客户端。
- 服务端实际版本 **6.2.11**（文件名写的是 6.2.6，以服务端 `INFO` 为准）。darwin-amd64 二进制 sha256：`7a4eb450d90a6ce9a2c651cfc4a0613b980a270c6426cbb6fa42d6c3beec9ce8`；jar sha256：`b56845f0a81aa0b6a0c32a309e69081ee7bdeadba9efff6374b0fe9af230db63`。

## 发现的问题
1. **jar 里的 darwin-arm64 构建不自包含**：动态链接 `/opt/homebrew/opt/openssl@3`，没装 Homebrew openssl 就无法启动（`dyld: Library not loaded`）。**不能原样用于发行**；原生 arm64 需要自行构建（静态链接或随包带 OpenSSL，或编译时关闭 TLS）。
2. darwin-amd64 构建只依赖 `libSystem`，可运行（Apple Silicon 经 Rosetta）。
3. 二进制由第三方库构建，来源未核实；发行版应自行从源码构建并固定哈希。
4. 观察（不影响验证）：`TokenBucketLimiter` 的 Lua 在桶不存在时只初始化、**不扣令牌**，容量 2 的桶前三次都放行。

## 未覆盖
Windows（jar 里只有 Redis 5.0.14.1 的 Windows 构建，本机无法运行）；原生 arm64；持久化与崩溃恢复；性能与内存；真实 backend（Spring Boot + `redisson-spring-boot-starter`）下的集成；Redisson 的公平锁 / 读写锁 / 信号量（backend 没用到）。
许可：Redis 6.2 / 7.2 为 BSD；7.4 起非 BSD，发行时要钉在 BSD 版本或改用 Valkey 等。
