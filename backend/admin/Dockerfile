# 运行阶段 - 使用 JRE 镜像
FROM eclipse-temurin:17-jre-alpine

WORKDIR /app

# ===================== 安装 adb 工具（Alpine 专用兼容版，不报错）=====================
# 切换阿里云源 + 安装 android-tools（adb 本体）
# iproute2: 用于容器内临时路由管理（SOCKS5 代理测试时流量经 nextHop 网关）
# 不再装 libcap / 打 setcap：容器以 root 运行，ip route 直接有权限
RUN sed -i 's/dl-cdn.alpinelinux.org/mirrors.aliyun.com/g' /etc/apk/repositories && \
    apk update && \
    apk add --no-cache android-tools curl iproute2
# ==================================================================================

# 创建 appuser：容器实际以 root 运行，该用户仅用于目录归属，
# 保留是为了与已有挂载卷（uid 1000）的属主一致
RUN addgroup -g 1000 appgroup && adduser -u 1000 -G appgroup -s /bin/bash -D appuser

# 预先创建目录结构（外部挂载前确保目录存在）
RUN mkdir -p /app/logs /app/upload /app/config /opt /app/logs/xxl-job/logs /home/appuser/data/script/ && chown -R appuser:appgroup /app && chown -R appuser:appgroup /home/appuser/data/

# 直接从本地 target 复制 JAR（本地已构建好）
COPY target/callfans-standard.jar /app/app.jar

# 以 root 运行：容器内需要执行 ip route 管理路由（SOCKS5 代理测试流量经 nextHop 网关），
# 非 root 即使给了 NET_ADMIN 也要靠 setcap 补偿，且 --cap-add 需要部署侧配合；
# 直接 root 运行省掉这层依赖（对外只暴露 8080，风险可控）。
USER root

# ==========================================
# 容器运行时挂载说明：
# /app/config - 配置文件目录（外部挂载 application-*.yaml 覆盖）
# /app/logs - 日志输出目录（外部挂载持久化日志）
# /app/upload - 文件上传存储目录
# ==========================================

# 暴露端口
EXPOSE 8080

# JVM 启动参数
ENV JAVA_OPTS="-Xms512m -Xmx1024m -XX:+UseG1GC -XX:+HeapDumpOnOutOfMemoryError"
ENV TZ="Asia/Shanghai"

# 启动命令
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]