# MQTT 设备对接手册（硬件工程师专用）

> 本手册是设备固件工程师对接本平台的**唯一参考文档**。从"拿到证书"到"设备上线、上报数据、收指令"全流程覆盖。只看这一份即可完成对接。

---

## 1. 对接总览（6 步上线）

```
① 从平台拿到证书材料
        │
        ▼
② 设备生成 EC 密钥对 + CSR，上传后端签发证书
        │
        ▼
③ 连 8884（mTLS 注册）→ 拿到运行用户名密码
        │
        ▼
④ 切连 8883（mTLS + 密码）→ 发 presence=online
        │
        ▼
⑤ 周期性上报：心跳 / 状态 / 传感器 / 事件
        │
        ▼
⑥ 订阅下行指令，执行后回 ACK
```

---

## 2. 你需要拿到的材料（从平台方获取）

### 2.1 平台方提供（通用）

| 文件 | 用途 | 说明 |
|---|---|---|
| `iot-ca.crt` | 验证 broker 身份 | CA 公钥，**所有设备通用**，找平台要一次即可 |

### 2.2 每台设备专属（管理员调签发接口后拿到）

| 材料 | 来源 | 说明 |
|---|---|---|
| 设备证书 `<MAC>.crt` | 后端签发接口返回 `certPem` | CN=设备 MAC，由 iot-ca 签发 |
| 设备私钥 `<MAC>.key` | **设备自己生成**（见第 3 步） | 与证书配对，永不出设备 |
| 绑定码 `bindCode` | 管理员创建时生成 | 6 位，印到设备标签给用户绑定用 |

> **关键概念**：`certPem`（接口返回的文本）= `<MAC>.crt`（存成文件）；`privateKeyPem` = `<MAC>.key`。是同一份东西的两种形态。

### 2.3 烧录进设备固件的文件清单

```
设备固件内置：
├── iot-ca.crt        （平台给，通用）
├── B4BFE90CDBA1.crt  （后端签发接口返回的 certPem）
└── B4BFE90CDBA1.key  （设备自己生成的私钥）
```

---

## 3. 第一步：设备生成密钥对 + CSR，上传后端签发

### 3.1 设备固件本地生成 EC P-256 密钥对

设备固件运行时自己生成（**私钥永不出设备，永不上传**）：

```python
# 固件示例（cryptography 库）
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives import serialization

privkey = ec.generate_private_key(ec.SECP256R1())  # 私钥，设备自管
pubkey = privkey.public_key()
```

### 3.2 生成 CSR（PKCS#10）

```bash
# 用 OpenSSL 模拟硬件生成 CSR
openssl ecparam -name prime256v1 -genkey -noout -out device.key
openssl req -new -key device.key -subj "/CN=B4BFE90CDBA1" -out device.csr
```

> **CSR 的 Subject CN 必须 = 设备 MAC**（12 位大写 hex，无分隔符），否则后端拒签。

### 3.3 上传 CSR 到后端签发证书

```
POST http://<后端地址>/api/admin/devices/{mac}/cert/issue
Authorization: Bearer <管理员JWT>
Content-Type: application/json

{ "csrPem": "-----BEGIN CERTIFICATE REQUEST-----\n..." }
```

**后端返回**（**只有证书，无私钥**）：

```json
{
  "code": 200,
  "data": {
    "deviceId": "B4BFE90CDBA1",
    "certPem": "-----BEGIN CERTIFICATE-----\n...",
    "serialNumber": "1a2bc383a1f",
    "validFrom": "2026-12-28T10:00:00",
    "validTo": "2027-12-28T10:00:00",
    "status": "CERT_ISSUED"
  }
}
```

> 设备拿到 `certPem` 后，连同自己保管的私钥，一起用于 mTLS 连接。**私钥永远在设备手里**。

### 3.4 后端校验链（设备端只需满足）

1. CSR 的 `CN` 必须 = 路径里的 `{mac}`
2. CSR 签名必须合法（用私钥自己签的）
3. MAC 格式：12 位大写 hex

---

## 4. 第二步：连 8884 注册（拿运行凭据）

### 4.1 连接参数

| 参数 | 值 |
|---|---|
| Host | `120.25.222.241`（生产）/ `127.0.0.1`（开发） |
| Port | `8884` |
| TLS | mTLS（携带设备证书） |
| CA | `iot-ca.crt` |
| Client Cert | `B4BFE90CDBA1.crt` |
| Client Key | `B4BFE90CDBA1.key` |
| ClientId | `device-B4BFE90CDBA1` |
| Username/Password | **留空**（8884 不走密码认证） |

### 4.2 计算注册签名

```
待签原文 = device + "|" + timestamp + "|" + nonce
算法 = ECDSA-SHA256（secp256r1）
输出 = Base64
```

### 4.3 发布注册请求

```
Topic: /provision/device/{mac}/register
QoS: 1
```

**Payload**：

```json
{
  "device": "B4BFE90CDBA1",
  "type": "register",
  "timestamp": 1735392000000,
  "data": {
    "product": "SmartHome-v1",
    "firmware": "1.0.0",
    "chip": "ESP32",
    "hardware_version": "V1.0",
    "nonce": "uuid-random-string",
    "pubkey": "-----BEGIN PUBLIC KEY-----\nMFkw...",
    "signature": "Base64(ECDSA签名)"
  }
}
```

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| device | string | 是 | 设备 MAC（12 位大写 hex） |
| type | string | 是 | 固定 `register` |
| timestamp | long | 是 | 毫秒时间戳（±5 分钟有效） |
| data.product | string | 是 | 产品型号 |
| data.firmware | string | 是 | 固件版本 |
| data.chip | string | 否 | 芯片型号 |
| data.hardware_version | string | 否 | 硬件版本 |
| data.nonce | string | 是 | 随机串（防重放，每次换新） |
| data.pubkey | string | 是 | 设备公钥 PEM（与 CSR 公钥一致） |
| data.signature | string | 是 | ECDSA-SHA256 签名 |

### 4.4 订阅注册响应

```
Topic: /provision/device/{mac}/config
QoS: 1
```

**成功响应**：

```json
{
  "success": true,
  "mqtt": {
    "host": "120.25.222.241",
    "port": 8883,
    "clientId": "device-B4BFE90CDBA1",
    "username": "dev_B4BFE90CDBA1",
    "password": "<一次性随机密码>",
    "keepAlive": 60
  },
  "will": {
    "topic": "device/B4BFE90CDBA1/will",
    "qos": 1,
    "retain": true,
    "payload": "{\"type\":\"offline\",\"reason\":\"connection_lost\"}"
  },
  "config": {
    "heartbeat_interval": 30,
    "sensor_batch_size": 32,
    "configVersion": 1
  }
}
```

> **关键**：`mqtt.host` 必须是公网 IP `120.25.222.241`，**不能是 127.0.0.1 或 8885**。`mqtt.port` 必须是 `8883`。

**失败响应**：

```json
{
  "success": false,
  "error": "DEVICE_NOT_AUTHORIZED",
  "message": "设备不在白名单"
}
```

**注册错误码**：

| error | 含义 | 排查 |
|---|---|---|
| INVALID_DEVICE_ID | MAC 格式错误 | 检查 12 位 hex |
| DEVICE_NOT_AUTHORIZED | 不在白名单 | 联系管理员后台添加设备 |
| INVALID_SIGNATURE | 签名验证失败 | 检查待签原文格式 |
| INVALID_TIMESTAMP | 时间戳超窗 | 校准设备 NTP |
| REPLAY_ATTACK | nonce 重复 | 每次注册换新 nonce |
| INVALID_PUBKEY | 公钥格式错误 | 检查 PEM 格式 |

---

## 5. 第三步：切连 8883（真正运行端口）

### 5.1 连接参数

| 参数 | 值 |
|---|---|
| Host | 注册响应里的 `mqtt.host` |
| Port | 注册响应里的 `mqtt.port`（**8883**） |
| TLS | mTLS（同一套设备证书） |
| ClientId | 注册响应里的 `mqtt.clientId` |
| Username | 注册响应里的 `mqtt.username` |
| Password | 注册响应里的 `mqtt.password` |
| KeepAlive | 60 秒 |

### 5.2 设置遗嘱消息（LWT）

连接 8883 时同时设置：

| 参数 | 值 |
|---|---|
| Topic | `device/{mac}/will` |
| QoS | 1 |
| Retain | true |
| Payload | `{"type":"offline","reason":"connection_lost"}` |

> 异常断开时 EMQX 自动发布，平台据此标记设备离线。

### 5.3 订阅下行指令

连上 8883 后**必须订阅**：

```
Topic: device/{mac}/command
QoS: 1
```

> 不订阅就收不到平台下发的指令。

---

## 6. 第四步：发上线消息（让平台看到"在线"）

```
Topic: device/{mac}/presence
QoS: 1, Retain: true
```

```json
{
  "device": "B4BFE90CDBA1",
  "type": "online",
  "timestamp": 1735392000000,
  "data": {
    "product": "SmartHome-v1",
    "firmware": "1.0.0"
  }
}
```

> 发完这条，前端设备列表显示"在线"——这就是上线成功的标志。

---

## 7. 第五步：周期性上报

### 7.1 心跳（每 30 秒）

```
Topic: device/{mac}/heartbeat
QoS: 0
```

```json
{
  "device": "B4BFE90CDBA1",
  "type": "heartbeat",
  "timestamp": 1735392000000,
  "data": {
    "uptime": 1234,
    "rssi": -65,
    "freeHeap": 200000
  }
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| data.uptime | long | 运行时长（秒） |
| data.rssi | int | 信号强度 |
| data.freeHeap | long | 剩余内存 |

> 后端据此判断设备是否在线。30 秒一次，KeepAlive=60。

### 7.2 状态（变化时发）

```
Topic: device/{mac}/state
QoS: 1, Retain: true
```

```json
{
  "device": "B4BFE90CDBA1",
  "type": "state",
  "timestamp": 1735392000000,
  "data": {
    "led": 1,
    "temperature": 25.6,
    "humidity": 60.0,
    "relay": [0, 1, 0, 0]
  }
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| data.led | int | LED 开关（0/1） |
| data.temperature | double | 温度（°C） |
| data.humidity | double | 湿度（%） |
| data.relay | array | 继电器通道状态 |

> Retain=true，新订阅者立即拿到最新状态。

### 7.3 传感器数据（批量上报）

```
Topic: device/{mac}/sensor
QoS: 0
```

```json
{
  "device": "B4BFE90CDBA1",
  "type": "sensor_batch",
  "timestamp": 1735392000000,
  "data": [
    { "sensor_key": "temp", "sensor_type": "temperature", "value": 25.6, "unit": "°C" },
    { "sensor_key": "hum", "sensor_type": "humidity", "value": 60.0, "unit": "%" }
  ]
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| data[].sensor_key | string | 传感器标识 |
| data[].sensor_type | string | temperature/humidity/odor 等 |
| data[].value | double | 数值 |
| data[].unit | string | 单位 |

### 7.4 事件（异常时发）

```
Topic: device/{mac}/event
QoS: 1
```

```json
{
  "device": "B4BFE90CDBA1",
  "type": "event",
  "timestamp": 1735392000000,
  "data": {
    "event": "boot",
    "message": "device up",
    "code": 200
  }
}
```

---

## 8. 第六步：接收下行指令并回 ACK

### 8.1 平台下发指令

```
Topic: device/{mac}/command
QoS: 1
```

```json
{
  "commandId": "cmd-uuid-xxx",
  "action": "set",
  "target": "led",
  "channel": 1,
  "params": { "state": 1 }
}
```

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| commandId | string | 是 | 指令唯一 ID（ACK 时原样返回） |
| action | string | 是 | set/get/toggle/start/reset/cancel |
| target | string | 是 | mos/led/servo/relay/ota/config |
| channel | int | 否 | 通道号（0=全部） |
| params | object | 是 | 参数 |

**action 枚举**：`set`（设置）/ `get`（查询）/ `toggle`（翻转）/ `start`（启动）/ `reset`（重置）/ `cancel`（取消）

**target 枚举**：`mos`（场效应管）/ `led`（指示灯）/ `servo`（舵机）/ `relay`（继电器）/ `ota`（固件升级）/ `config`（配置下发）

### 8.2 设备执行后回 ACK

```
Topic: device/{mac}/ack
QoS: 1
```

```json
{
  "device": "B4BFE90CDBA1",
  "commandId": "cmd-uuid-xxx",
  "type": "ack",
  "success": true,
  "message": "led on",
  "timestamp": 1735392000000,
  "data": { "led": 1 }
}
```

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| commandId | string | 是 | 与下行指令的 commandId 一致 |
| success | boolean | 是 | 是否执行成功 |
| message | string | 否 | 结果描述 |
| data | object | 否 | 返回数据 |

> **⚠️ 关键**：`commandId`、`success`、`message` 必须在 **JSON 顶层**，不能放在 `data` 里。否则后端识别不出来，指令会超时。

### 8.3 指令关联机制

```
平台下发 command：commandId = "cmd-001"
    │
    ▼
设备执行后回 ack：commandId = "cmd-001"（原样返回）
    │
    ▼
平台根据 commandId 匹配指令记录，更新 status = 2（成功）
```

> 30 秒内没收到 ACK，指令 status 置为 4（超时）。

---

## 9. OTA 固件升级

收到 `target=ota` 的指令后，设备执行升级并上报进度：

```
Topic: device/{mac}/ota_progress
QoS: 1
```

```json
{
  "device": "B4BFE90CDBA1",
  "type": "ota_progress",
  "timestamp": 1735392000000,
  "data": {
    "otaState": "downloading",
    "otaProgress": 45,
    "otaVersion": "1.1.0",
    "commandId": "cmd-uuid-xxx"
  }
}
```

| otaState | 说明 |
|---|---|
| accepted | 已接受升级指令 |
| downloading | 固件下载中 |
| verifying | 校验固件（MD5/SHA256） |
| flashing | 写入 Flash |
| rebooting | 重启中 |
| success | 升级成功 |
| failed | 升级失败 |

---

## 10. 端口与 QoS 策略汇总

### 10.1 端口清单

| 端口 | 用途 | TLS | 认证 | 设备能否连 |
|---|---|---|---|---|
| 8884 | 设备注册 | mTLS | 客户端证书（无密码） | ✅ 连 |
| 8883 | 设备业务运行 | mTLS | 客户端证书 + 用户名密码 | ✅ 连 |
| 8885 | 后端内部 | mTLS | 客户端证书（无密码） | ❌ **禁止连** |

> 8885 只绑 127.0.0.1，不公网开放。设备连 8885 会绕过设备密码认证，安全风险极高。

### 10.2 Topic 与 QoS 汇总

| Topic | 方向 | QoS | Retain | 说明 |
|---|---|---|---|---|
| /provision/device/{mac}/register | 上行 | 1 | false | 注册请求 |
| /provision/device/{mac}/config | 下行 | 1 | false | 注册响应 |
| device/{mac}/presence | 上行 | 1 | true | 在线状态 |
| device/{mac}/will | 上行(LWT) | 1 | true | 遗嘱消息 |
| device/{mac}/heartbeat | 上行 | 0 | false | 心跳 |
| device/{mac}/state | 上行 | 1 | true | 设备状态 |
| device/{mac}/sensor | 上行 | 0 | false | 传感器数据 |
| device/{mac}/event | 上行 | 1 | false | 事件 |
| device/{mac}/command | 下行 | 1 | false | 平台指令 |
| device/{mac}/ack | 上行 | 1 | false | 指令回执 |
| device/{mac}/ota_progress | 上行 | 1 | false | OTA 进度 |

---

## 11. 时间格式与 Topic 命名

| 占位符 | 说明 |
|---|---|
| `{mac}` | 设备 MAC，12 位大写 hex，如 `B4BFE90CDBA1`（无冒号无连字符） |

| 场景 | 格式 | 示例 |
|---|---|---|
| MQTT payload | 毫秒时间戳（long） | `1735392000000` |

---

## 12. 证书与密钥安全要求

| 材料 | 存储位置 | 安全要求 |
|---|---|---|
| iot-ca.crt | 设备固件内置 | 公开可分发 |
| 设备证书 `<MAC>.crt` | 设备固件内置 | 烧录时写入 |
| 设备私钥 `<MAC>.key` | 设备安全存储（eFuse/Flash 加密区） | **永不出设备，永不上传，永不落库** |

> **禁止**：私钥明文落库、日志打印、通过 HTTP 返回（除首次创建时）。

---

## 13. 常见问题排查

| 现象 | 原因 | 解决 |
|---|---|---|
| TLS 握手报 `unknown ca` | 设备证书不是 iot-ca 签发 | 用 CA 重新签发，检查证书 issuer=My-IoT-Root-CA |
| 注册返回 DEVICE_NOT_AUTHORIZED | 设备不在白名单 | 联系管理员后台添加设备（自动写白名单） |
| 注册返回 INVALID_SIGNATURE | 签名算错 | 检查待签原文：`device\|timestamp\|nonce`，算法 ECDSA-SHA256 |
| 注册返回 INVALID_TIMESTAMP | 设备时钟不准 | 校准 NTP |
| 注册返回 REPLAY_ATTACK | nonce 重复 | 每次注册换新随机 nonce |
| 8883 连接被拒 | 用户名密码错或过期 | 确认注册响应里的凭据 |
| 设备上线但前端不显示在线 | presence 没发或 QoS 错 | 检查 presence QoS=1, Retain=true |
| ACK 后端收不到 | commandId 放错位置 | 放 JSON 顶层，不能放 data 里 |
| 指令超时 | 设备没订阅 command topic | 确认订阅 `device/{mac}/command` |
| 传感器数据丢 | QoS=0 网络抖动 | 关键数据改 QoS=1 |
| 设备频繁掉线 | 心跳间隔不对 | 保持 30 秒一次，KeepAlive=60 |

---

## 14. 上线验收 Checklist

设备完成对接后，逐项确认：

- [ ] 设备能连 8884（mTLS 握手成功）
- [ ] 注册请求被后端接受，拿到 `mqtt.host=120.25.222.241`、`port=8883`
- [ ] 能切连 8883（mTLS + 密码认证通过）
- [ ] 发了 `presence=online`，前端设备列表显示"在线"
- [ ] 每 30 秒发一次 heartbeat
- [ ] 状态变化时发 state（Retain=true）
- [ ] 传感器数据批量上报到 sensor topic
- [ ] 订阅了 `device/{mac}/command`
- [ ] 收到指令后执行，回 ACK 且 commandId 在 JSON 顶层
- [ ] OTA 进度能正常上报（otaState 各状态流转正确）

全部打勾 = 设备对接完成。

---

## 15. 本地跑通模拟器（device_onboarding_simulator.py）

> **目的**：不写一行固件代码，用 Python 脚本模拟一台真实设备，把"生成密钥对 → CSR → 后端签发 → 8884 注册 → 8883 运行"整条链路跑一遍。
> **文件位置**：`web-module/src/main/resources/python/device_onboarding_simulator.py`

### 15.1 前置准备（按顺序做完）

| # | 事项 | 说明 |
|---|---|---|
| 1 | 后端已启动（prod profile，8080） | 服务器日志看到 `Started WebModuleApplication` 即可 |
| 2 | EMQX 已启动，8883/8884 端口可达 | `netstat -ano | findstr "8883 8884"` |
| 3 | 已拿到管理员 JWT | 用管理员账号调 `POST /api/auth/login` 拿 token |
| 4 | 已在后台创建一台设备 | `POST /api/admin/devices`，记下返回的 `deviceId`（MAC）和 `bindCode` |
| 5 | 本地有 iot-ca.crt 文件 | 从服务器 `/opt/myapp/certs/iot-ca.crt` 拷贝到本地 |
| 6 | Python 3.10+ 已装依赖 | `pip install paho-mqtt cryptography` |

### 15.2 准备管理员 JWT

```bash
# 调登录接口拿 token（替换账号密码）
curl -X POST http://127.0.0.1:8080/api/auth/login ^
  -H "Content-Type: application/json" ^
  -d "{\"username\":\"admin\",\"password\":\"<你的密码>\",\"captchaKey\":\"<captchaKey>\",\"captchaCode\":\"<验证码>\"}"
```

返回的 `data.token` 就是下面 `--token` 参数要用的 JWT。

### 15.3 运行模拟器（Windows PowerShell）

> ⚠️ **关键：`--ca` 必须与你连的 EMQX 服务端证书是同一套 CA**。
> - 如果本地 EMQX 用的是 **dev 证书**（server_key\server.crt，issuer=My-IoT-Root-CA）→ 用 `server_key\iot-ca.crt`
> - 如果本地 EMQX 用的是 **prod 证书**（prod_key\server.crt，issuer=CN=iot-ca）→ 用 `prod_key\iot-ca.crt`
> - 判断方法：`openssl s_client -connect 127.0.0.1:8884 -showcerts` 看 issuer= 那行

```powershell
# 本地 EMQX 用 prod 证书（issuer=CN=iot-ca）→ 用 prod_key 这套 CA
python D:\data\c_code\Java\WM_LAOHUA\web-module\src\main\resources\python\device_onboarding_simulator.py `
    --mac B4BFE90CDBA1 `
    --host 127.0.0.1 `
    --api-base http://127.0.0.1:8080 `
    --token <管理员JWT> `
    --ca D:\data\mqtt_auth_key\prod_key\iot-ca.crt
```

**参数说明**：

| 参数 | 说明 | 示例 |
|---|---|---|
| `--mac` | 设备 MAC（12 位大写 hex，必须是后台已创建的） | `B4BFE90CDBA1` |
| `--host` | EMQX 地址（本地跑填 `127.0.0.1`，跑远程填 `120.25.222.241`） | `127.0.0.1` |
| `--api-base` | 后端 HTTP 地址 | `http://127.0.0.1:8080` |
| `--token` | 管理员 JWT（调 CSR 签发接口用） | `eyJhbGciOi...` |
| `--ca` | iot-ca.crt 本地路径 | `D:\...\iot-ca.crt` |
| `--provision-port` | 可选，默认 8884 | - |

### 15.4 预期输出（成功链路）

```
============================================================
模拟设备: B4BFE90CDBA1  EMQX: 127.0.0.1
============================================================
[步骤3] 已现场生成设备 EC P-256 密钥对（私钥永不出设备）
[步骤4] 提交 CSR 到后端: http://127.0.0.1:8080/api/admin/devices/B4BFE90CDBA1/cert/issue
[步骤4] 后端签发成功 - serial=1a2bc383a1f, validTo=2028-01-29T18:35:31, status=CERT_ISSUED
[步骤4] 证书已写入: C:\Users\...\Temp\wm_device_sim\B4BFE90CDBA1.crt
[步骤4] 私钥已写入: C:\Users\...\Temp\wm_device_sim\B4BFE90CDBA1.key

========== 步骤5：注册（127.0.0.1:8884） ==========
[OK] 已连接 8884
[OUT] 已发布注册请求
[IN] 注册响应 - /provision/device/B4BFE90CDBA1/config
{ "code": 0, "data": { "mqtt": { "host": "120.25.222.241", "port": 8883, ... } } }
[OK] 注册成功
[INFO] 已断开 8884

========== 步骤6：业务运行（120.25.222.241:8883） ==========
[OK] 已连接 8883
[OUT] presence/online
[OK] 心跳线程启动（每 30 秒）

[INFO] 设备运行中。现在可手动走步骤7：
       POST http://127.0.0.1:8080/api/user/devices/bind
       {"deviceId":"B4BFE90CDBA1","bindCode":"<管理员创建时拿到的绑定码>"}
       Ctrl+C 退出
```

看到 `presence/online` + 心跳每 30 秒输出一次 = **整条链路跑通**。

### 15.5 常见报错对照

| 报错 | 原因 | 解决 |
|---|---|---|
| `提交 CSR 失败: 401 Unauthorized` | JWT 过期或没带 | 重新登录拿新 JWT |
| `后端签发失败: CSR CN 与设备 MAC 不一致` | `--mac` 与后台设备的 MAC 对不上 | 核对后台创建时返回的 `deviceId` |
| `[ERR] 连接 8884 失败，返回码: X` | mTLS 握手失败 | 检查 `--ca` 路径是否指向 iot-ca.crt |
| `[ERR] 注册超时` | 后端没收到注册请求 | 确认 EMQX 8884 端口在监听、后端 PROVISION 客户端已订阅 |
| `[FATAL] 注册失败，退出` | 设备不在白名单或未启用 | 后台检查设备状态、白名单是否 enabled |
| `[ERR] 连接 8883 失败` | 注册返回的用户名密码错 | 检查后端 `device_mqtt_auth` 表是否有该设备记录 |

### 15.6 验证设备上线（另开窗口）

模拟器跑起来后，另开一个终端验证：

```powershell
# 1. 看后端日志，应能看到 presence/heartbeat 消息被处理
Get-Content D:\data\c_code\Java\WM_LAOHUA\web-module.log -Wait -Tail 20

# 2. 或调设备列表接口，确认状态变为 ONLINE
curl -H "Authorization: Bearer <用户JWT>" http://127.0.0.1:8080/api/user/devices
```

### 15.7 后续：用户绑定（步骤 7）

模拟器只跑设备侧，**绑定动作要用户自己调**：

```powershell
curl -X POST http://127.0.0.1:8080/api/user/devices/bind `
  -H "Authorization: Bearer <普通用户JWT>" `
  -H "Content-Type: application/json" `
  -d "{\"deviceId\":\"B4BFE90CDBA1\",\"bindCode\":\"<6位绑定码>\"}"
```

绑定后设备才会出现在该用户的设备列表里。
