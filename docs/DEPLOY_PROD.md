# WM_LAOHUA 生产部署文档

> **版本**：v1.0  **日期**：2026-12-26  **目标环境**：阿里云 ECS（Alibaba Cloud Linux 3）

---

## 0. 代码侧已修正的问题（部署前必读）

| 项 | 代码实际值 | 说明 |
|---|---|---|
| 包名 | `com.my.*` | 已从 `com.womi` 重命名 |
| 后端 MQTT 认证 | 纯 mTLS，**不需要用户名密码** | [MqttConfig.java](../web-module/src/main/java/com/womi/webmodule/mqtt/core/MqttConfig.java) username/password 为空即跳过 |
| 证书 | `certs/iot-ca.crt`、`certs/java-client.p12` | 相对路径，WorkingDirectory 必须为 `/opt/myapp` |
| 注册响应 mqtt.port | 8883 | [DeviceRegisterServiceImpl](../web-module/src/main/java/com/womi/webmodule/service/mqtt/impl/DeviceRegisterServiceImpl.java) 读 `mqtt.device.port` |
| 设备下发 host | `mqtt.device.host=${MQTT_DEVICE_HOST:${MQTT_HOST}}` | prod 已配，下发公网 IP |
| 日志路径 | `/var/log/my/webmodule.log` | 不再是 `/var/log/womi/` |

> **注意**：`MQTT_USERNAME` / `MQTT_PASSWORD` 不是后端连接用的。后端纯 mTLS 认证。这些变量名对应数据库 `device_mqtt_auth` 里的设备凭据，由 EMQX 校验。

---

## 1. 上线前检查清单

```bash
# ① MySQL
mysql -u root -p -e "SHOW DATABASES LIKE 'smart_device';"
mysql -u root -p smart_device -e "SHOW TABLES;"
mysql -u root -p -e "SELECT user,host FROM mysql.user WHERE user='java_user';"
mysql -u root -p smart_device -e "SELECT username,device_id,enabled FROM device_mqtt_auth LIMIT 5;"

# ② Redis
systemctl status redis
redis-cli -a '你的密码' ping          # 应返回 PONG
ss -tlnp | grep 6379                    # 必须只有 127.0.0.1:6379
redis-cli -a '你的密码' CONFIG GET maxmemory

# ③ EMQX
emqx ctl listeners                      # 8883/8884/8885 都 running=true
emqx ctl conf show authentication       # MySQL 认证器 + smart_device
ss -tlnp | grep -E '8883|8884|8885'      # 8885 必须 127.0.0.1:8885

# ④ 目录
mkdir -p /opt/myapp/certs /data/firmware /var/log/my
chmod 700 /opt/myapp/certs
```

---

## 2. 数据库初始化

```sql
-- 建专用账号（不要用 root）
CREATE USER IF NOT EXISTS 'java_user'@'127.0.0.1' IDENTIFIED BY '你的密码';
GRANT SELECT, INSERT, UPDATE, DELETE ON smart_device.* TO 'java_user'@'127.0.0.1';
FLUSH PRIVILEGES;

-- 导入完整 SQL（首次）
-- mysql -u root -p smart_device < /opt/myapp/sql/smart_device.sql
```

```bash
# Redis 配置确认
grep -E '^bind|^requirepass|^maxmemory' /etc/redis.conf
# bind 127.0.0.1
# requirepass 你的密码
# maxmemory 256mb
# maxmemory-policy allkeys-lru
```

---

## 3. 上传文件（本地 Windows PowerShell）

```powershell
# 打包
$env:JAVA_HOME='D:\IntelliJ IDEA 2026.2.1\jbr'
.\mvnw.cmd -q -DskipTests clean package

# 上传 JAR
scp .\web-module\target\web-module-*.jar root@120.25.222.241:/opt/myapp/webmodule.jar

# 上传证书
scp D:\data\mqtt_auth_key\server_key\iot-ca.crt   root@120.25.222.241:/opt/myapp/certs/
scp D:\data\mqtt_auth_key\server_key\java-client.p12 root@120.25.222.241:/opt/myapp/certs/

# 上传 SQL（首次）
scp .\web-module\src\main\resources\sql\smart_device.sql root@120.25.222.241:/opt/myapp/sql/
```

---

## 4. /opt/myapp/.env

```bash
# ===== 数据库 =====
DB_HOST=127.0.0.1
DB_USERNAME=java_user
DB_PASSWORD=你的MySQL密码

# ===== Redis =====
REDIS_HOST=127.0.0.1
REDIS_PASSWORD=你的Redis密码

# ===== MQTT =====
MQTT_HOST=127.0.0.1
MQTT_DEVICE_HOST=120.25.222.241
# 注意：后端纯 mTLS，不需要 MQTT_USERNAME/MQTT_PASSWORD

# ===== Spring =====
SPRING_PROFILES_ACTIVE=prod

# ===== 可选覆盖 =====
# OTA_BASE_URL=https://你的域名/firmware/
# CORS_ALLOWED_ORIGINS=https://你的前端域名
# MQTT_RUNTIME_CLIENT_ID=wm-laohua-server-prod
# MQTT_PROVISION_CLIENT_ID=wm-laohua-provision-prod

# ===== 时区 =====
TZ=Asia/Shanghai
```

```bash
chmod 600 /opt/myapp/.env
chmod 600 /opt/myapp/certs/*
```

---

## 5. /etc/systemd/system/myapp.service

```ini
[Unit]
Description=WM_LAOHUA IoT Backend (Spring Boot)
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

---

## 6. 启动与日志

```bash
systemctl daemon-reload
systemctl enable myapp
systemctl start myapp

systemctl status myapp
journalctl -u myapp -f
tail -f /var/log/my/webmodule.log
```

---

## 7. 阿里云安全组入方向

| 端口 | 来源 | 用途 |
|---|---|---|
| 8080 | 0.0.0.0/0 | 应用 API |
| 8883 | 0.0.0.0/0 | 设备 mTLS 业务 |
| 8884 | 0.0.0.0/0 | 设备注册 mTLS |
| 22 | 你的管理 IP | SSH |
| 18083 | 仅临时你的 IP | EMQX Dashboard |
| **8885** | **禁止** | 后端内部，只绑 127.0.0.1 |
| **6379** | **禁止** | Redis |
| **3306** | **禁止** | MySQL |

---

## 8. 验证步骤

```bash
# 应用状态
systemctl status myapp
ss -tlnp | grep 8080

# 中间件连通
redis-cli -a '密码' ping
mysql -u java_user -p'密码' -e "SELECT 1 FROM smart_device.device_mqtt_auth LIMIT 1;"
emqx ctl clients list     # 应有 wm-laohua-server-prod-* 和 wm-laohua-provision-prod-*

# 健康检查
curl http://127.0.0.1:8080/actuator/health    # {"status":"UP"}

# 注册链路验证（设备端）
# 设备连 8884 注册 → 收到响应：
#   mqtt.host = 120.25.222.241  ← 必须是公网 IP
#   mqtt.port = 8883             ← 必须是 8883
```

---

## 9. 常见失败排查

| 现象 | 根因 | 解决 |
|---|---|---|
| Unknown database | SQL 没导入 | `mysql smart_device < /opt/myapp/sql/smart_device.sql` |
| Access denied | 账号 host 不对 | 确认 `'java_user'@'127.0.0.1'` |
| Redis NOAUTH | .env 没加载 | 确认 EnvironmentFile 路径 |
| EMQX ssl_error | 证书链不对 | 设备证书必须由 iot-ca 签发 |
| 8885 被公网访问 | 监听绑了 0.0.0.0 | emqx.conf 改 `127.0.0.1:8885` |
| 注册响应返回 8885 | 旧代码 | 确认 JAR 是最新包 |
| OOM | 内存不足 | `-Xmx512m` 已设 |
| 日志目录权限 | /var/log/my 不存在 | `mkdir -p /var/log/my` |
| ClassNotFoundException com.womi | IDEA 运行配置旧 | 改为 `com.my.webmodule.WebModuleApplication` |

---

## 10. 安全收尾

```bash
# 轮换密码
passwd
# MySQL: ALTER USER 'java_user'@'127.0.0.1' IDENTIFIED BY '新密码';
# Redis: CONFIG SET requirepass '新密码'

# 权限收紧
chmod 600 /opt/myapp/.env
chmod 600 /opt/myapp/certs/*
chmod 700 /opt/myapp/certs

# 确认未暴露
ss -tlnp | grep -E '3306|6379|8885'    # 全部 127.0.0.1
```

---

## 11. 升级发布流程

```bash
# 1. 停止旧服务
systemctl stop myapp

# 2. 备份旧 JAR
cp /opt/myapp/webmodule.jar /opt/myapp/webmodule.jar.bak

# 3. 上传新 JAR
scp .\web-module\target\web-module-*.jar root@120.25.222.241:/opt/myapp/webmodule.jar

# 4. 启动
systemctl start myapp
systemctl status myapp

# 5. 回滚（如有问题）
systemctl stop myapp
mv /opt/myapp/webmodule.jar.bak /opt/myapp/webmodule.jar
systemctl start myapp
```
