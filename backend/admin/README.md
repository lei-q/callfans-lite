# Callfans Admin Docker 配置指南

## 目录结构

```
admin/
├── Dockerfile              # Docker 镜像构建文件
├── docker-compose.yml      # Docker Compose 编排
├── .dockerignore          # Docker 构建排除文件
├── config-template/       # 外部配置模板（复制到 config/ 使用）
│   ├── application.yaml
│   ├── application-sso.yaml
│   ├── application-mobile.yaml
│   └── logback.xml
├── config/                # 运行时配置文件目录（需手动创建）
│   ├── application.yaml   # 覆盖默认配置
│   └── ...
├── logs/                   # 日志输出目录（自动创建）
├── upload/                 # 文件上传目录（自动创建）
└── README.md
```

## 快速开始

### 1. 构建镜像

```bash
cd admin
docker build -t callfans-admin:latest .
```

### 2. 使用 Docker Compose 运行

```bash
# 启动所有服务（MySQL + Redis + Admin）
docker-compose up -d --build

# 查看日志
docker-compose logs -f callfans-admin

# 停止服务
docker-compose down
```

### 3. 单独运行（使用外部配置）

```bash
# 创建配置目录
mkdir -p config logs upload

# 复制配置模板（可选）
cp config-template/* config/

# 编辑配置文件
vim config/application-sso.yaml  # 修改数据库、Redis 等配置

# 构建镜像
docker build -t callfans-admin:latest .

# 运行容器
docker run -d \
  --name callfans-admin \
  -p 8080:8080 \
  -v $(pwd)/config:/app/config:ro \
  -v $(pwd)/logs:/app/logs \
  -v $(pwd)/upload:/app/upload \
  -e SPRING_PROFILES_ACTIVE=prod \
  -e SPRING_DATASOURCE_URL=jdbc:mysql://host:3306/xxx \
  -e SPRING_DATASOURCE_USERNAME=root \
  -e SPRING_DATASOURCE_PASSWORD=xxx \
  -e SPRING_DATA_REDIS_HOST=host \
  -e SPRING_DATA_REDIS_PORT=6379 \
  callfans-admin:latest
```

## 配置说明

### 环境变量

| 变量 | 说明 | 默认值 |
|-----|------|-------|
| `SPRING_PROFILES_ACTIVE` | 激活的 Spring Profile；模块配置由 `spring.config.import` 加载，无需写 `sso,mobile,social`。容器部署传 `prod`；**本机 IDEA 直接启动不传时默认 `local`**（`application-local.yaml` 把 MySQL/Redis/OSS 等中间件地址指向 `172.25.1.217`） | `local`（容器传 `prod`） |
| `SPRING_DATASOURCE_URL` | 数据库连接 URL | - |
| `SPRING_DATASOURCE_USERNAME` | 数据库用户名 | `root` |
| `SPRING_DATASOURCE_PASSWORD` | 数据库密码 | - |
| `SPRING_DATA_REDIS_HOST` | Redis 主机 | `redis` |
| `SPRING_DATA_REDIS_PORT` | Redis 端口 | `6379` |
| `GUYUAN_PROFILE` | 文件上传路径 | `/app/upload` |
| `JAVA_OPTS` | JVM 参数 | `-Xms512m -Xmx1024m` |
| `TZ` | 时区 | `Asia/Shanghai` |

### 外部配置文件挂载

容器内路径 | 宿主机路径 | 说明
---------|----------|------
`/app/config` | `./config` | 配置文件（Spring YAML）
`/app/logs` | `./logs` | 日志输出目录
`/app/upload` | `./upload` | 上传文件存储

### 日志文件

容器内日志输出到 `/app/logs`：

- `admin-info.log` - INFO 级别日志
- `admin-error.log` - ERROR 级别日志
- `admin-scan.log` - 扫描操作日志
- `admin-user.log` - 用户操作日志

### 日志配置

自定义 `logback.xml` 可放在 `./config/` 目录，通过环境变量指定：

```yaml
# config/application.yaml
logging:
  config: /app/config/logback.xml
```

## 常用命令

```bash
# 进入容器调试
docker exec -it callfans-admin /bin/bash

# 查看实时日志
docker logs -f callfans-admin

# 重启服务
docker-compose restart callfans-admin

# 查看容器状态
docker-compose ps

# 查看资源使用
docker stats callfans-admin
```

## 生产环境建议

1. **修改默认密码**: 更新 `docker-compose.yml` 中的数据库和 Redis 密码
2. **配置外部数据库**: 使用生产级 MySQL 和 Redis 服务
3. **配置日志持久化**: 确保 `./logs` 目录定期备份
4. **配置健康检查**: 根据实际需求调整监控参数
5. **安全加固**:
   - 使用非 root 用户运行
   - 配置 firewall 规则
   - 启用 TLS/SSL

## 故障排查

```bash
# 查看容器日志
docker logs callfans-admin

# 查看 Spring Boot  Actuator 状态
curl http://localhost:8080/actuator/health

# 查看环境变量
docker exec callfans-admin env

# 检查端口占用
netstat -tlnp | grep 8080

# 检查磁盘空间
docker system df
```