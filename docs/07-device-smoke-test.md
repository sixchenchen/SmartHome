# 设备全链路冒烟测试（本地 Windows 执行）

> 目标：从"证书"开始，用 Python 模拟一台真实设备，跑通"登录拿 JWT → 创建设备 → CSR 签发 → 8884 注册 → 8883 上线"全流程。
> 服务器已就绪：后端 `http://120.25.222.241`（Nginx 80 反代到 8080），EMQX `120.25.222.241:8883/8884`。
> 你每跑完一步，把输出贴给我，我判断是否正常再继续。

---

## 准备：本地材料清单（都在 `D:\data\mqtt_auth_key\`）

| 文件 | 用途 |
|---|---|
| `iot-ca.crt` | 信任锚（验证 EMQX 服务端证书） |
| `B4BFE90CDBA1.crt` | 测试设备证书（如果后端 CSR 流程走通则用后端签发的；备用） |
| `B4BFE90CDBA1.key` | 测试设备私钥（备用） |

Python 依赖（已装过就跳过）：
```powershell
pip install paho-mqtt cryptography requests
```

---

## 步骤 1：拿管理员 JWT（登录）

登录需要验证码，流程是：**先取验证码 → 登录**。

### 1.1 取验证码

```powershell
curl -X POST http://120.25.222.241/api/auth/captcha
```

返回示例：
```json
{ "code": 200, "data": { "captchaId": "xxxx-uuid", "image": "base64..." } }
```

> 把返回的 `captchaId` 记下来。`image` 是 base64 的验证码图片——**人工肉眼识别**那 4 位字符（或者你前端登录页平时怎么填就怎么填）。

### 1.2 用验证码登录

```powershell
curl -X POST http://120.25.222.241/api/auth/login `
  -H "Content-Type: application/json" `
  -d "{\"username\":\"admin\",\"password\":\"<你的密码>\",\"captchaId\":\"<上一步的captchaId>\",\"captchaCode\":\"<验证码4位>\"}"
```

返回示例：
```json
{ "code": 200, "data": { "token": "eyJhbGci...", "expiresIn": 7200 } }
```

**✅ 成功判据**：返回 `code=200` 且 `data.token` 是一长串 JWT。
把这个 `token` 记下来，后面所有请求都用它。

> 贴给我：登录接口的完整返回（token 可以打码中间部分，我只要看 code 和有没有 token）。

---

## 步骤 2：确认设备已创建（可选，若已存在则跳过）

如果后台已经有 `B4BFE90CDBA1` 这台设备，直接跳到步骤 3。如果没有，先创建：

```powershell
curl -X POST http://120.25.222.241/api/admin/devices `
  -H "Authorization: Bearer <JWT>" `
  -H "Content-Type: application/json" `
  -d "{\"deviceId\":\"B4BFE90CDBA1\",\"deviceName\":\"测试设备\"}"
```

**✅ 成功判据**：返回 `code=200`，`data.bindCode` 是 6 位绑定码。

> 贴给我：返回的 `bindCode` 和 `certStatus`。

---

## 步骤 3：跑 Python 模拟器（核心）

这个脚本会自动完成：生成 EC 密钥对 → 生成 CSR → 调后端签发 → 连 8884 注册 → 连 8883 上线。

```powershell
python D:\data\c_code\Java\WM_LAOHUA\web-module\src\main\resources\python\device_onboarding_simulator.py `
    --mac B4BFE90CDBA1 `
    --host 120.25.222.241 `
    --api-base http://120.25.222.241 `
    --token <步骤1拿到的JWT> `
    --ca D:\data\mqtt_auth_key\iot-ca.crt
```

**注意参数变化**（跟本地测试时不同）：
- `--host` = **120.25.222.241**（远程服务器 EMQX）
- `--api-base` = **http://120.25.222.241**（走 Nginx 80 端口）
- `--ca` = **D:\data\mqtt_auth_key\iot-ca.crt**（刚生成的 CA，指纹 C8:58:F8...）

### 预期输出（逐步判读）

| 输出 | 含义 |
|---|---|
| `[步骤3] 已现场生成设备 EC P-256 密钥对` | ✅ 本地生成密钥 |
| `[步骤4] 后端签发成功 - serial=..., status=CERT_ISSUED` | ✅ CSR 签发成功 |
| `[OK] 已连接 8884` | ✅ **TLS 握手通过**（证书体系自洽的关键标志） |
| `[OK] 注册成功` + 拿到 mqtt 配置 | ✅ 白名单校验通过 |
| `[OK] 已连接 8883` | ✅ 运行时连接成功 |
| `[OUT] presence/online` | ✅ **设备上线** |

> **把完整输出贴给我**。如果某一步报错（比如 TLS 失败、DEVICE_NOT_AUTHORIZED），贴错误，我帮你定位。

---

## 步骤 4：验证设备在线（另开窗口）

模拟器跑起来后，验证后端真的收到了设备消息：

```powershell
# 4.1 查设备列表，确认 B4BFE90CDBA1 状态是 ONLINE
curl -H "Authorization: Bearer <JWT>" http://120.25.222.241/api/admin/devices
```

**✅ 成功判据**：设备 `B4BFE90CDBA1` 的状态字段显示在线/ONLINE。

> 贴给我：设备状态那一行。

---

## 步骤 5：用户绑定（可选）

如果要让普通用户看到这台设备：

```powershell
curl -X POST http://120.25.222.241/api/user/devices/bind `
  -H "Authorization: Bearer <普通用户JWT>" `
  -H "Content-Type: application/json" `
  -d "{\"deviceId\":\"B4BFE90CDBA1\",\"bindCode\":\"<步骤2拿到的bindCode>\"}"
```

---

## 排错速查表

| 报错 | 原因 | 处理 |
|---|---|---|
| 步骤1 登录 401 | 验证码错/过期 | 重新取验证码，尽快登录 |
| 步骤3 `certificate verify failed` | --ca 路径错 | 必须是 D:\data\mqtt_auth_key\iot-ca.crt |
| 步骤3 `DEVICE_NOT_AUTHORIZED` | 设备不在白名单 | 回步骤2创建设备 |
| 步骤3 8884 连不上 | 安全组没开 8884 | 阿里云安全组放行 8883/8884 |
| 步骤3 8883 连不上 | 用户名密码错 | 看后端日志 device_mqtt_auth 表 |
| 步骤4 设备不在线 | presence 没发出去 | 贴模拟器完整输出 |
