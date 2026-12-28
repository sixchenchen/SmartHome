# HTTP 接口对接文档（服务器 ↔ 客户端）

> 面向前端开发、App 开发、第三方对接方。所有接口均基于 Spring Boot 3.4.4 真实代码，路径、字段、权限码未臆造。

---

## 1. 通用约定

### 1.1 基础信息

| 项 | 值 |
|---|---|
| 协议 | HTTPS（生产）/ HTTP（开发） |
| Base URL | `http://120.0.0.1:8080`（开发）/ `http://120.25.222.241`（生产 Nginx 反代） |
| API 前缀 | `/api` |
| 编码 | UTF-8 |
| 时间格式 | `yyyy-MM-dd HH:mm:ss` 或 ISO-8601 |

### 1.2 统一响应结构（ApiResponse）

```json
{
  "code": 200,
  "message": "success",
  "data": {},
  "timestamp": "2026-12-28T10:00:00"
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| code | int | 200=成功；其他=业务错误码（见第 6 章） |
| message | string | 提示信息 |
| data | T | 业务数据，失败时为 null |
| timestamp | string | 服务器时间 |

### 1.3 鉴权方式

除登录/注册/验证码外，所有接口必须带 Header：

```
Authorization: Bearer <JWT_ACCESS_TOKEN>
```

Token 过期后用 refreshToken 调 `/api/auth/refresh` 换新。

### 1.4 分页结构

分页接口的 `data` 为 MyBatis-Plus Page：

```json
{
  "records": [],
  "total": 100,
  "size": 10,
  "current": 1,
  "pages": 10
}
```

Query 参数：`pageNum`（默认 1）、`pageSize`（默认 10）。

---

## 2. 认证模块

### 2.1 获取验证码

```
POST /api/auth/captcha
免认证
```

**请求体**（可选）：

```json
{ "type": "image", "target": "" }
```

| 字段 | 类型 | 说明 |
|---|---|---|
| type | string | image(默认)/sms/email |
| target | string | 短信填手机号、邮箱填邮箱，图片可不传 |

**响应 data**：

```json
{
  "captchaId": "9f1c2e8a-...",
  "captchaType": "image",
  "imageBase64": "data:image/png;base64,iVBORw0KGgo...",
  "expireIn": 300
}
```

### 2.2 登录

```
POST /api/auth/login
免认证
```

**请求体**：

```json
{
  "username": "admin",
  "password": "<密码>",
  "captchaId": "9f1c2e8a-...",
  "captchaCode": "8k2p"
}
```

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| username | string | 是 | 用户名 |
| password | string | 是 | 密码（HTTPS 传输） |
| captchaId | string | 条件必填 | 验证码开启时必填 |
| captchaCode | string | 条件必填 | 验证码值 |

**响应 data**：

```json
{
  "token": "<JWT>",
  "refreshToken": "<REFRESH_JWT>",
  "username": "admin",
  "nickname": "超级管理员",
  "avatar": null,
  "lastLoginTime": "2026-12-27 09:30:00",
  "roles": ["ROLE_ADMIN"],
  "permissions": ["device:create", "device:read", "command:send"],
  "expiresAt": "2026-12-29 10:00:00"
}
```

### 2.3 注册

```
POST /api/auth/register
免认证
```

**请求体**：

```json
{
  "username": "zhangsan",
  "password": "Pass1234",
  "nickname": "张三",
  "email": "zhangsan@example.com",
  "phone": "13800138000"
}
```

| 字段 | 类型 | 校验 |
|---|---|---|
| username | string | 4-32 位，字母数字下划线 |
| password | string | 8-64 位，含字母+数字 |
| nickname | string | ≤64 |
| email | string | 邮箱格式 |
| phone | string | 手机号格式 |

**响应 data**：`{ userId: 100, username: "zhangsan", nickname: "张三" }`

### 2.4 刷新 Token

```
POST /api/auth/refresh
免认证
```

**请求体**：`{ "refreshToken": "<REFRESH_JWT>" }`

**响应 data**：同登录（返回新的 token + refreshToken）

### 2.5 登出

```
POST /api/auth/logout
需登录
```

**请求体**（可选）：`{ "refreshToken": "<REFRESH_JWT>" }`

---

## 3. 用户设备模块

> 前缀 `/api/user/devices`，所有接口需登录。

### 3.1 绑定设备

```
POST /api/user/devices/bind
```

**请求体**：

```json
{ "deviceId": "B4BFE90CDBA1", "bindCode": "A3F9K2" }
```

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| deviceId | string | 是 | 设备 MAC（12 位大写 hex） |
| bindCode | string | 是 | 管理员创建时生成的 6 位绑定码 |

### 3.2 解绑设备

```
POST /api/user/devices/unbind
```

**请求体**：`{ "deviceId": "B4BFE90CDBA1" }`（bindCode 可省略）

### 3.3 我的设备列表

```
GET /api/user/devices/my?pageNum=1&pageSize=10
```

**响应 data（分页）**：

| 字段 | 类型 | 说明 |
|---|---|---|
| deviceId | string | MAC |
| deviceName | string | 设备名 |
| product | string | 产品型号 |
| firmware | string | 固件版本 |
| online | int | 0=离线 1=在线 |
| lastOnlineTime | datetime | |
| uptime | long | 运行时长（秒） |
| currentState | object | 当前状态 |
| otaState | string | OTA 状态 |
| otaProgress | int | OTA 进度 0-100 |
| bindCode | string | 绑定码 |

### 3.4 设备详情

```
GET /api/user/devices/{deviceId}
```

**响应 data**：比列表多 `online(Boolean)`、`offlineReason`、`configVersion`、`bindTime`。

### 3.5 修改设备

```
PUT /api/user/devices/{deviceId}
```

**请求体**：`{ "deviceName": "客厅灯", "location": "北京市朝阳区" }`

### 3.6 设备在线状态

```
GET /api/user/devices/{deviceId}/online
```

**响应 data**：`{ "deviceId": "B4BFE90CDBA1", "online": true, "lastHeartbeatTime": "2026-12-28 10:00:00", "offlineReason": null }`

---

## 4. 指令与 OTA 模块

### 4.1 下发指令（单台）

```
POST /api/user/devices/control
```

**请求体**：

```json
{
  "deviceId": "B4BFE90CDBA1",
  "action": "set",
  "target": "led",
  "channel": 1,
  "params": { "state": 1 }
}
```

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| deviceId | string | 是 | 设备 MAC |
| action | string | 是 | set/get/toggle/start/reset/cancel |
| target | string | 是 | mos/led/servo/relay/ota/config |
| channel | int | 否 | 通道号（0=全部） |
| params | object | 是 | 参数，如 `{"state":1}` |

**响应 data**：`"cmd-uuid-xxx"`（commandId）

### 4.2 批量下发指令

```
POST /api/user/devices/{deviceId}/commands/batch
```

**请求体**：

```json
{
  "items": [
    { "action": "set", "target": "led", "channel": 1, "params": { "state": 1 } },
    { "action": "set", "target": "relay", "channel": 2, "params": { "state": 0 } }
  ]
}
```

**响应 data**：`["cmd-uuid-1", "cmd-uuid-2"]`

### 4.3 指令历史

```
GET /api/user/devices/{deviceId}/commands?status=2&pageNum=1&pageSize=10
```

**响应 data（分页）**：

| 字段 | 类型 | 说明 |
|---|---|---|
| commandId | string | UUID |
| action | string | 指令动作 |
| target | string | 目标外设 |
| status | int | 0待下发/1已下发/2成功/3失败/4超时/5取消 |
| errorMsg | string | 失败原因 |
| responsePayload | object | 设备 ACK 响应 |
| sendTime | datetime | |
| ackTime | datetime | |
| createTime | datetime | |

### 4.4 指令统计

```
GET /api/user/devices/{deviceId}/commands/stats
```

**响应 data**：`{ "pending": 0, "sent": 5, "success": 4, "failed": 1, "timeout": 0, "cancelled": 0, "total": 5 }`

### 4.5 取消指令

```
POST /api/user/commands/{commandId}/cancel
```

**响应 data**：`true`（是否取消成功）

### 4.6 OTA 检查更新

```
GET /api/user/ota/check/{deviceId}
```

**响应 data**：

```json
{
  "hasNewVersion": true,
  "firmwareId": 5,
  "latestVersion": "1.1.0",
  "releaseNotes": "修复温度采集",
  "size": 1024000
}
```

### 4.7 发起 OTA

```
POST /api/user/ota/start/{deviceId}
```

### 4.8 OTA 进度查询

```
GET /api/user/ota/progress/{deviceId}
```

**响应 data**：

```json
{
  "deviceId": "B4BFE90CDBA1",
  "otaState": "downloading",
  "otaStateText": "下载中",
  "otaProgress": 45,
  "otaVersion": "1.1.0",
  "commandId": "cmd-uuid-xxx",
  "finished": false,
  "running": true
}
```

### 4.9 OTA 重试

```
POST /api/user/ota/retry/{deviceId}
```

---

## 5. 监控与告警模块

### 5.1 传感器数据

```
GET /api/user/devices/{deviceId}/sensors?sensorKey=temperature&pageNum=1&pageSize=20
```

**响应 data（分页）**：

| 字段 | 类型 | 说明 |
|---|---|---|
| sensorKey | string | 传感器标识 |
| sensorType | string | temperature/humidity/odor 等 |
| sensorValue | double | 数值 |
| unit | string | °C/%/ppm |
| timestamp | datetime | 采集时间 |

### 5.2 最新传感器值

```
GET /api/user/devices/{deviceId}/sensors/latest
```

**响应 data**：`[{ "sensorKey": "temp", "value": 25.6, "unit": "°C", "timestamp": "..." }]`

### 5.3 设备事件

```
GET /api/user/devices/{deviceId}/events?type=boot&pageNum=1&pageSize=20
```

**响应 data（分页）**：

| 字段 | 类型 | 说明 |
|---|---|---|
| type | string | 事件类型 |
| event | string | 事件名 |
| message | string | 描述 |
| payload | object | 原始数据 |
| timestamp | datetime | |

### 5.4 设备状态历史

```
GET /api/user/devices/{deviceId}/states?pageNum=1&pageSize=20
```

### 5.5 告警列表

```
GET /api/user/alerts?status=0&level=3&pageNum=1&pageSize=10
```

**响应 data（分页）**：

| 字段 | 类型 | 说明 |
|---|---|---|
| deviceId | string | |
| alertLevel | int | 1提示/2一般/3严重 |
| alertType | string | threshold/offline/fault |
| message | string | |
| value | double | 触发值 |
| threshold | double | 阈值 |
| status | int | 0未处理/1已确认/2已解决 |
| handledBy | string | |
| handledTime | datetime | |

### 5.6 确认告警

```
POST /api/user/alerts/{id}/ack
```

---

## 6. 错误码表

| code | 含义 | 处理建议 |
|---|---|---|
| 200 | 成功 | - |
| 1001 | 缺少必要参数 | 检查必填字段 |
| 1002 | 参数值非法 | 检查格式（MAC、手机号等） |
| 4010 | 用户名或密码错误 | 检查账号密码 |
| 4011 | 账号已禁用 | 联系管理员 |
| 4012 | RefreshToken 无效 | 重新登录 |
| 4014 | 未登录或 token 过期 | 重新登录 |
| 4030 | 验证码已过期 | 重新获取 |
| 4031 | 验证码错误 | 重新输入 |
| 4200 | 设备不存在 | 检查 deviceId |
| 4201 | 设备离线 | 检查设备电源 |
| 4203 | 设备ID格式错误 | MAC 必须 12 位 hex |
| 4205 | 绑定码错误 | 检查机身二维码 |
| 4206 | 已绑定该设备 | 无需重复绑定 |
| 4207 | 设备已被他人绑定 | - |
| 4209 | 未绑定该设备 | 先绑定 |
| 4210 | 无权操作该设备 | 先绑定 |
| 4212 | 设备MAC已存在 | 换 MAC 或删除旧记录 |
| 4301 | OTA 正在进行中 | 等待完成 |
| 4303 | 已是最新版本 | 无需升级 |
| 4600 | 请求过于频繁 | 稍后再试 |
| 5000 | 系统异常 | 联系后端 |

---

## 7. 用户资料模块

### 7.1 获取个人资料

```
GET /api/user/profile
```

**响应 data**：`{ userId, username, nickname, email, phone, avatar, roles, permissions, lastLoginTime }`

### 7.2 修改个人资料

```
PUT /api/user/profile
```

**请求体**：`{ "nickname": "张三", "email": "zhangsan@ex.com", "phone": "13800138000", "avatar": "/files/avatar/x.png" }`

### 7.3 修改密码

```
PUT /api/user/password
```

**请求体**：`{ "oldPassword": "<旧密码>", "newPassword": "<新密码>" }`

> 成功后强制下线，需重新登录。

### 7.4 登录日志

```
GET /api/user/login-logs?pageNum=1&pageSize=10
```

---

## 8. 公共模块

### 8.1 字典表

```
GET /api/common/dictionaries
需登录
```

**响应 data**：`{ "roles": [...], "deviceStatus": {...}, "otaStates": {...} }`（字典表，供下拉框用）

### 8.2 上传头像

```
POST /api/common/upload/avatar
Multipart 表单
```

| 字段 | 类型 | 必填 |
|---|---|---|
| file | MultipartFile | 是 |

**响应 data**：`{ "url": "/files/avatar/uuid.png", "size": 102400, "contentType": "image/png" }`

---

## 9. WebSocket 实时推送

### 9.1 连接

```
ws://127.0.0.1:8080/ws
Subprotocol: STOMP over SockJS
Header: Authorization: Bearer <JWT>
```

### 9.2 订阅目的地

| 目的地前缀 | 用途 |
|---|---|
| `/topic/device/{mac}` | 设备状态/传感器实时推送 |
| `/queue/user` | 个人告警/OTA 进度推送 |

### 9.3 推送消息格式

```json
{
  "type": "state",
  "deviceId": "B4BFE90CDBA1",
  "timestamp": "2026-12-28T10:00:00",
  "data": { "led": 1, "temperature": 25.6 }
}
```

| type 值 | 说明 |
|---|---|
| state | 设备状态变化 |
| sensor | 传感器数据 |
| alert | 告警触发 |
| ota_progress | OTA 进度更新 |
