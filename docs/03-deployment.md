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

## 4. 构建与上传（本地 Windows）

```powershell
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

## 5. 环境变量（/opt/myapp/.env）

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

## 6. systemd 服务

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

---

## 7. Nginx 反代配置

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

## 8. 阿里云安全组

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

## 9. 验证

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

## 10. 升级发布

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

## 11. 常见问题

| 现象 | 根因 | 解决 |
|---|---|---|
| Unknown database | SQL 没导入 | `mysql smart_device < /opt/myapp/sql/smart_device.sql` |
| Access denied | 账号 host 不对 | 确认 `'java_user'@'127.0.0.1'` |
| EMQX ssl_error | 证书链不对 | 设备证书必须由 iot-ca 签发 |
| 8885 被公网访问 | 监听绑了 0.0.0.0 | emqx.conf 改 `127.0.0.1:8885` |
| OOM | 内存不足 | `-Xmx512m` 已设 |
| ClassNotFoundException | 旧包名 | 启动类 `com.my.webmodule.WebModuleApplication` |
