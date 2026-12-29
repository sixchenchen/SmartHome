# 后端部署文档

> 面向运维工程师。基于阿里云 ECS（Alibaba Cloud Linux 3）生产环境。

---

## 1. 环境概览

| 组件 | 版本 | 地址 | 说明 |
|---|---|---|---|
| JDK | 17 | - | Spring Boot 3.4.4 要求 |
| MySQL | 8.4 | 127.0.0.1:3306 | 库 smart_device |
| Redis | 7.x | 127.0.0.1:6379 | 仅本机 |
| EMQX | 5.7.0 | 127.0.0.1 | 8883/8884/8885 |
| Nginx | - | 0.0.0.0:80 | 反代 /api /ws /files |
| 后端 | Spring Boot | 127.0.0.1:8080 | prod profile |

公网 IP：`120.25.222.241`

---

## 2. 上线前检查

```bash
# MySQL
mysql -u root -p -e "SHOW DATABASES LIKE 'smart_device';"
mysql -u root -p smart_device -e "SHOW TABLES;"

# Redis
redis-cli ping          # PONG
ss -tlnp | grep 6379    # 必须 127.0.0.1:6379

# EMQX
emqx ctl listeners      # 8883/8884/8885 running
ss -tlnp | grep -E '8883|8884|8885'

# 目录
mkdir -p /opt/myapp/certs /data/firmware /var/log/my
chmod 700 /opt/myapp/certs
```

---

## 3. 数据库初始化

```sql
-- 专用账号（不用 root）
CREATE USER IF NOT EXISTS 'java_user'@'127.0.0.1' IDENTIFIED BY '<DB_PASSWORD>';
GRANT SELECT, INSERT, UPDATE, DELETE ON smart_device.* TO 'java_user'@'127.0.0.1';
FLUSH PRIVILEGES;

-- 导入 SQL
mysql -u root -p smart_device < /opt/myapp/sql/smart_device.sql
```

---

## 4. 打包成 webmodule.jar（本地 Windows）

### 4.1 前置：设置 JAVA_HOME（必须）

项目是 Java 17，如果 IDEA 用了 JDK 26 会报 `ClassCircularityError`。打包前先强制指向项目可用的 JBR：

```powershell
$env:JAVA_HOME='D:\IntelliJ IDEA 2026.2.1\jbr'
```

> 这一步在每个新开的 PowerShell 窗口都要设一次（不持久化）。

### 4.2 执行打包（用 Maven，dev 环境）

在项目根目录 `d:\data\c_code\Java\WM_LAOHUA` 下，用系统安装的 **Maven**（不是 mvnw 包装器）：

```powershell
# 打包时激活 dev 环境（jar 里内嵌 dev 配置）
mvn -DskipTests clean package
```

> 打包默认走 `application-dev.yml`（本地开发配置）。**不在打包阶段指定 prod**——prod 配置留到运行时通过环境变量切换（见 4.5）。

**参数说明**：
| 参数 | 作用 |
|---|---|
| `-DskipTests` | 跳过测试（打包快） |
| `clean` | 先清理 target 目录 |
| `package` | 编译 + 打 jar |

**多模块说明**：项目是三模块（common / business / web），`package` 会自动按依赖顺序先编 common、business，再编 web-module 产出最终 jar。

### 4.3 验证产物

打包成功后，jar 在这里：

```
web-module/target/web-module-*.jar
```

验证：

```powershell
# 看 jar 是否生成、多大（正常约 50-80MB）
Get-ChildItem .\web-module\target\web-module-*.jar

# 验证是可执行 jar（含 Main-Class）
jar tf .\web-module\target\web-module-*.jar | Select-String "WebModuleApplication"
```

### 4.4 确认启动类

jar 的启动主类是 `com.my.webmodule.WebModuleApplication`（之前从 com.womi 改过来的）。如果启动报 `ClassNotFoundException`，检查 pom 里的 mainClass 配置。

### 4.5 运行时切换到 prod（关键）

jar 包内嵌的是 dev 配置，**上线服务器时必须用环境变量覆盖成 prod**，否则会连本地数据库/本地 MQTT：

```bash
# 服务器上运行 jar 时指定 prod
java -jar /opt/myapp/webmodule.jar --spring.profiles.active=prod
```

或通过环境变量（推荐，配合 systemd）：

```bash
# /opt/myapp/.env 或 systemd Environment=
SPRING_PROFILES_ACTIVE=prod
```

> 本地 dev → 服务器 prod 的切换，**全部靠 `SPRING_PROFILES_ACTIVE` 环境变量完成**，jar 本身不用重新打包。数据库/Redis/MQTT 的地址密码也都在 prod 配置或环境变量里覆盖。

---

## 5. 上传到服务器（本地 Windows）

```powershell
# 上传 JAR（重命名为 webmodule.jar）
scp .\web-module\target\web-module-*.jar root@120.25.222.241:/opt/myapp/webmodule.jar

# 上传证书
scp D:\data\mqtt_auth_key\server_key\iot-ca.crt   root@120.25.222.241:/opt/myapp/certs/
scp D:\data\mqtt_auth_key\server_key\java-client.p12 root@120.25.222.241:/opt/myapp/certs/

# 上传 SQL（首次）
scp .\web-module\src\main\resources\sql\smart_device.sql root@120.25.222.241:/opt/myapp/sql/
```

---

## 6. 环境变量（/opt/myapp/.env）

```bash
# ===== 数据库 =====
DB_HOST=127.0.0.1
DB_USERNAME=java_user
DB_PASSWORD=<DB_PASSWORD>

# ===== Redis =====
REDIS_HOST=127.0.0.1
REDIS_PASSWORD=<REDIS_PASSWORD>

# ===== MQTT =====
MQTT_HOST=127.0.0.1
MQTT_DEVICE_HOST=120.25.222.241

# ===== Spring =====
SPRING_PROFILES_ACTIVE=prod

# ===== 时区 =====
TZ=Asia/Shanghai
```

```bash
chmod 600 /opt/myapp/.env
chmod 600 /opt/myapp/certs/*
```

---

## 7. systemd 服务

```ini
# /etc/systemd/system/myapp.service
[Unit]
Description=WM_LAOHUA IoT Backend
After=network.target mysql.service redis.service emqx.service

[Service]
Type=simple
User=root
WorkingDirectory=/opt/myapp
EnvironmentFile=/opt/myapp/.env
ExecStart=/usr/bin/java -Xms256m -Xmx512m -XX:+UseG1GC \
    -Dspring.profiles.active=prod \
    -jar /opt/myapp/webmodule.jar
SuccessExitStatus=143
Restart=on-failure
RestartSec=5
LimitNOFILE=65535
StandardOutput=append:/var/log/my/webmodule.log
StandardError=append:/var/log/my/webmodule.log

[Install]
WantedBy=multi-user.target
```

```bash
systemctl daemon-reload
systemctl enable myapp
systemctl start myapp
```

### 7.1 运维常用命令速查

> 日常重启 / 查状态 / 重载，直接复制执行。

#### 重启各服务

```bash
# 重启 Java 后端（改完 .env 或换 jar 后必做）
systemctl restart myapp

# 重启 Redis
systemctl restart redis

# 重启 EMQX（改完 emqx.conf 后必做）
systemctl restart emqx
```

#### 查看各服务启动状态

```bash
# Java 后端：看 active (running) 和最近日志
systemctl status myapp
tail -50 /var/log/my/webmodule.log

# Redis：PONG 即正常
systemctl status redis
redis-cli -a '<REDIS_PASSWORD>' ping

# EMQX：看 listeners 是否 running
systemctl status emqx
emqx ctl listeners
```

#### Java 重载配置与启动

```bash
# 1. 改完 /opt/myapp/.env 后，必须先重载 systemd，再重启服务
systemctl daemon-reload
systemctl restart myapp

# 2. 确认进程实际带的环境变量（验证 .env 是否生效）
systemctl show myapp -p Environment

# 3. 首次安装：启用开机自启 + 启动
systemctl enable myapp
systemctl start myapp

# 4. 停止
systemctl stop myapp
```

#### 一键重启全部依赖 + 后端（紧急排障用）

```bash
systemctl restart redis emqx myapp
sleep 3
systemctl status redis emqx myapp
```

---

## 8. Nginx 反代配置

```nginx
server {
    listen 80;
    server_name 120.25.222.241;

    location /api/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
    }

    location /ws {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
    }

    location /files/ {
        proxy_pass http://127.0.0.1:8080;
    }

    location /actuator/ {
        proxy_pass http://127.0.0.1:8080;
    }
}
```

---

## 9. 阿里云安全组

| 端口 | 来源 | 用途 |
|---|---|---|
| 80 | 0.0.0.0/0 | Nginx 前端 |
| 8883 | 0.0.0.0/0 | 设备 mTLS 业务 |
| 8884 | 0.0.0.0/0 | 设备注册 mTLS |
| 22 | 你的 IP | SSH |
| 18083 | 临时 | EMQX Dashboard |
| **8885** | **禁止** | 后端内部，只绑 127.0.0.1 |
| **6379** | **禁止** | Redis |
| **3306** | **禁止** | MySQL |

---

## 10. 验证

```bash
# 应用状态
systemctl status myapp
ss -tlnp | grep 8080

# 健康检查
curl http://127.0.0.1:8080/actuator/health    # {"status":"UP"}

# 前端入口
curl http://120.25.222.241/

# 设备注册链路（设备端）
# 注册响应必须：mqtt.host = 120.25.222.241, mqtt.port = 8883
```

---

## 11. 升级发布

```bash
# 停止旧服务
systemctl stop myapp

# 备份
cp /opt/myapp/webmodule.jar /opt/myapp/webmodule.jar.bak

# 上传新 JAR
scp .\web-module\target\web-module-*.jar root@120.25.222.241:/opt/myapp/webmodule.jar

# 启动
systemctl start myapp

# 回滚
systemctl stop myapp
mv /opt/myapp/webmodule.jar.bak /opt/myapp/webmodule.jar
systemctl start myapp
```

---

## 12. 常见问题

| 现象 | 根因 | 解决 |
|---|---|---|
| Unknown database | SQL 没导入 | `mysql smart_device < /opt/myapp/sql/smart_device.sql` |
| Access denied | 账号 host 不对 | 确认 `'java_user'@'127.0.0.1'` |
| EMQX ssl_error | 证书链不对 | 设备证书必须由 iot-ca 签发 |
| 8885 被公网访问 | 监听绑了 0.0.0.0 | emqx.conf 改 `127.0.0.1:8885` |
| OOM | 内存不足 | `-Xmx512m` 已设 |
| ClassNotFoundException | 旧包名 | 启动类 `com.my.webmodule.WebModuleApplication` |
