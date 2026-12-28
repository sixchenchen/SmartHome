# 管理端 API 全量接口文档（Admin / Control）

> 面向后端管理系统、运维后台开发。覆盖管理员所有操作接口。所有接口需 `Authorization: Bearer <JWT>`，且需对应 `@PreAuthorize` 权限码。

---

## 1. 管理端设备模块

> 前缀 `/api/admin/devices`

### 1.1 创建设备

```
POST /api/admin/devices
权限：device:create
```

**请求体**：

```json
{
  "deviceId": "B4BFE90CDBA1",
  "deviceName": "客厅温湿度节点",
  "product": "SmartHome-v1",
  "location": "北京市朝阳区"
}
```

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| deviceId | string | 是 | MAC（12 位大写 hex） |
| deviceName | string | 否 | 空则用 MAC |
| product | string | 否 | 产品型号 |
| location | string | 否 | 安装位置 |

**响应 data**：

```json
{
  "deviceId": "B4BFE90CDBA1",
  "bindCode": "A3F9K2",
  "certStatus": "PENDING_CERT"
}
```

> 创建后自动：生成 6 位 bindCode、写 device_info、写 device_whitelist、插 device_cert(status=PENDING_CERT)。

### 1.2 设备列表

```
GET /api/admin/devices?pageNum=1&pageSize=10&keyword=B4BF
权限：device:list
```

**响应 data（分页）**：

| 字段 | 类型 | 说明 |
|---|---|---|
| id | long | |
| deviceId | string | MAC |
| deviceName | string | |
| product | string | |
| firmware | string | 固件版本 |
| location | string | |
| bindCode | string | 绑定码 |
| online | boolean | |
| lastOnlineTime | datetime | |
| lastHeartbeatTime | datetime | |
| uptime | long | 运行时长 |
| currentState | object | |
| otaState | string | |
| otaProgress | int | |
| createTime | datetime | |

### 1.3 设备详情

```
GET /api/admin/devices/{id}
权限：device:read
```

### 1.4 编辑设备

```
PUT /api/admin/devices/{id}
权限：device:update
```

**请求体**：`{ "deviceName": "新名称", "product": "新产品", "location": "新位置" }`

### 1.5 删除设备

```
DELETE /api/admin/devices/{id}
权限：device:delete
```

> 删除时物理删除 device_whitelist（防设备"死灰复燃"）。

### 1.6 查询绑定用户

```
GET /api/admin/devices/{id}/bindings
权限：device:read
```

**响应**：`{ bindingId, userId, username, nickname, bindTime, bindStatus }`

### 1.7 管理员强制解绑

```
POST /api/admin/devices/{id}/unbind
权限：device:unbind
```

**请求体**：`{ "userId": 100 }`

### 1.8 管理员下发指令

```
POST /api/admin/devices/{id}/command
权限：command:send
```

**请求体**：

```json
{ "action": "set", "target": "led", "channel": 1, "params": { "state": 1 } }
```

### 1.9 在线统计

```
GET /api/admin/devices/online-stats
权限：device:list
```

**响应**：`{ "total": 100, "online": 85, "offline": 15, "abnormal": 3 }`

### 1.10 导出 CSV

```
GET /api/admin/devices/export?keyword=B4BF
权限：device:list
```

**响应**：CSV 文件流（带 UTF-8 BOM）。

---

## 2. 设备证书模块

> 前缀 `/api/admin/devices`

### 2.1 上传 CSR 签发证书

```
POST /api/admin/devices/{mac}/cert/issue
权限：device:create
```

**请求体**：

```json
{ "csrPem": "-----BEGIN CERTIFICATE REQUEST-----\n..." }
```

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| csrPem | string | 是 | PKCS#10 CSR（CN 必须 = URL 中的 mac） |

**响应 data**：

```json
{
  "deviceId": "B4BFE90CDBA1",
  "certPem": "-----BEGIN CERTIFICATE-----\n...",
  "serialNumber": "1a2bc383a1f",
  "validFrom": "2026-12-28T10:00:00",
  "validTo": "2027-12-28T10:00:00",
  "status": "CERT_ISSUED"
}
```

> **不返回私钥**。私钥在设备手里。CN 不匹配、CSR 签名非法会返回 400。

---

## 3. 管理端 OTA 模块

> 前缀 `/api/admin/ota`

### 3.1 上传固件

```
POST /api/admin/ota/firmware/upload
权限：firmware:upload
Content-Type: multipart/form-data
```

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| file | file | 是 | .bin 文件 |
| version | string | 是 | 版本号 |
| product | string | 是 | 产品型号 |
| releaseNotes | string | 否 | 更新说明 |

**响应 data**：`{ id, version, product, url, md5, sha256, size }`

### 3.2 固件列表

```
GET /api/admin/ota/firmware?pageNum=1&pageSize=10&product=SmartHome-v1
权限：ota:list
```

### 3.3 固件详情

```
GET /api/admin/ota/firmware/{id}
权限：ota:list
```

### 3.4 启用/禁用固件

```
PUT /api/admin/ota/firmware/{id}/status
权限：firmware:upload
```

**请求体**：`{ "status": 1 }`（0=禁用 1=启用）

### 3.5 删除固件

```
DELETE /api/admin/ota/firmware/{id}
权限：firmware:delete
```

### 3.6 批量下发 OTA

```
POST /api/admin/ota/batch-dispatch?firmwareId=5&targetProduct=SmartHome-v1
权限：ota:create
```

**响应**：`15`（成功下发设备数）

### 3.7 OTA 任务列表

```
GET /api/admin/ota/tasks?pageNum=1&pageSize=10
权限：ota:list
```

**响应 data（分页）**：

| 字段 | 类型 | 说明 |
|---|---|---|
| id | long | |
| firmwareId | long | |
| targetVersion | string | |
| totalCount | int | |
| successCount | int | |
| failedCount | int | |
| pendingCount | int | |
| status | int | |
| operator | string | |
| createTime | datetime | |

### 3.8 OTA 任务详情

```
GET /api/admin/ota/tasks/{id}
权限：ota:list
```

**响应**：含 `devices: [{ deviceId, deviceName, otaState, otaProgress, errorMsg }]`

### 3.9 取消 OTA 任务

```
POST /api/admin/ota/tasks/{id}/cancel
权限：ota:cancel
```

**响应**：`3`（取消的子任务数）

---

## 4. 管理端用户模块

> 前缀 `/api/admin/users`

### 4.1 用户列表

```
GET /api/admin/users?pageNum=1&pageSize=10&keyword=zhang
权限：user:list
```

**响应 data（分页）**：

| 字段 | 类型 |
|---|---|
| id | long |
| username | string |
| nickname | string |
| email | string |
| phone | string |
| status | int |
| roles | list |
| lastLoginTime | datetime |

### 4.2 创建用户

```
POST /api/admin/users
权限：user:create
```

**请求体**：

```json
{
  "username": "zhangsan",
  "password": "Pass1234",
  "nickname": "张三",
  "email": "zhangsan@ex.com",
  "phone": "13800138000",
  "roleCodes": ["USER"],
  "status": 1
}
```

### 4.3 用户详情

```
GET /api/admin/users/{id}
权限：user:list
```

**响应**：比列表多 `deviceCount, loginCount, permissions`。

### 4.4 编辑用户

```
PUT /api/admin/users/{id}
权限：user:update
```

### 4.5 启用/禁用用户

```
PUT /api/admin/users/{id}/status
权限：user:update
```

**请求体**：`{ "status": 0 }`（0=禁用 1=启用）

### 4.6 分配角色

```
PUT /api/admin/users/{id}/roles
权限：user:update
```

**请求体**：`{ "roleCodes": ["USER", "ADMIN"] }`

### 4.7 用户设备列表

```
GET /api/admin/users/{id}/devices
权限：user:list
```

### 4.8 强制解绑设备

```
POST /api/admin/users/{id}/force-unbind
权限：device:unbind
```

**请求体**：`{ "deviceId": "B4BFE90CDBA1" }`

### 4.9 删除用户

```
DELETE /api/admin/users/{id}
权限：user:delete
```

---

## 5. 管理端角色模块

> 前缀 `/api/admin/roles`

### 5.1 角色列表

```
GET /api/admin/roles?pageNum=1&pageSize=10
权限：role:list
```

| 字段 | 类型 |
|---|---|
| id | long |
| roleCode | string |
| roleName | string |
| description | string |
| status | int |
| builtIn | int（1=内置不可删） |
| userCount | long |
| permissionCount | long |

### 5.2 所有角色（下拉用）

```
GET /api/admin/roles/all
权限：role:list
```

### 5.3 角色详情（含权限 ID）

```
GET /api/admin/roles/{id}
权限：role:list
```

### 5.4 创建角色

```
POST /api/admin/roles
权限：role:create
```

**请求体**：`{ "roleCode": "OPERATOR", "roleName": "运维员", "description": "设备运维", "status": 1 }`

### 5.5 编辑角色

```
PUT /api/admin/roles/{id}
权限：role:update
```

### 5.6 启用/禁用角色

```
PUT /api/admin/roles/{id}/status
权限：role:update
```

### 5.7 删除角色

```
DELETE /api/admin/roles/{id}
权限：role:delete
```

> 内置角色（builtIn=1）不可删除。

### 5.8 角色权限详情

```
GET /api/admin/roles/{id}/permissions
权限：role:list
```

### 5.9 分配权限

```
PUT /api/admin/roles/{id}/permissions
权限：role:assign-permission
```

**请求体**：`{ "permissionIds": [1, 2, 3] }`（空数组=清空）

---

## 6. 管理端权限模块

> 前缀 `/api/admin/permissions`

### 6.1 权限列表

```
GET /api/admin/permissions?pageNum=1&pageSize=10&permType=API
权限：permission:list
```

| 字段 | 类型 |
|---|---|
| id | long |
| permCode | string（如 device:create） |
| permName | string |
| permType | string（MENU/BUTTON/API/ACTION） |
| resource | string |
| action | string |
| status | int |

### 6.2 所有权限（下拉用）

```
GET /api/admin/permissions/all
权限：permission:list
```

### 6.3 创建权限

```
POST /api/admin/permissions
权限：permission:create
```

**请求体**：`{ "permCode": "device:export", "permName": "导出设备", "permType": "BUTTON", "resource": "device", "action": "export" }`

### 6.4 编辑权限

```
PUT /api/admin/permissions/{id}
权限：permission:update
```

> permCode 创建后不可修改。

### 6.5 删除权限

```
DELETE /api/admin/permissions/{id}
权限：permission:delete
```

> 被角色引用时禁止删除（返回 4022 PERMISSION_IN_USE）。

---

## 7. 运维看板模块

> 前缀 `/api/admin`

### 7.1 仪表盘汇总

```
GET /api/admin/dashboard/summary
权限：device:list
```

**响应 data**：

| 字段 | 类型 |
|---|---|
| deviceTotal | long |
| onlineCount | long |
| offlineCount | long |
| todayCommandCount | long |
| todayFailedCount | long |
| failureRate | double |
| otaRunningCount | long |
| unhandledAlertCount | long |

### 7.2 全平台指令查询

```
GET /api/admin/commands?pageNum=1&pageSize=10&status=2
权限：device:list
```

### 7.3 全平台告警

```
GET /api/admin/alerts?pageNum=1&pageSize=10&level=3
权限：alert:list
```

### 7.4 处理告警

```
PUT /api/admin/alerts/{id}/status
权限：alert:handle
```

**请求体**：`{ "status": 2 }`（1=已确认 2=已解决）

### 7.5 审计日志

```
GET /api/admin/audit-logs?pageNum=1&pageSize=10
权限：device:list
```

---

## 8. 死信队列模块

> 前缀 `/api/admin/dead-letters`，权限统一 `hasRole('ADMIN')`

### 8.1 死信列表

```
GET /api/admin/dead-letters?pageNum=1&pageSize=10
```

| 字段 | 类型 | 说明 |
|---|---|---|
| id | long | |
| topic | string | 失败的 MQTT topic |
| payload | string | 原始消息 |
| errorMsg | string | 失败原因 |
| isRetryable | int | |
| status | int | 0未处理/1已重放/2已忽略 |
| retryCount | int | |

### 8.2 查看详情

```
GET /api/admin/dead-letters/{id}
```

### 8.3 忽略

```
POST /api/admin/dead-letters/{id}/ignore
```

### 8.4 重放

```
POST /api/admin/dead-letters/{id}/replay
```

---

## 9. 权限码速查表

| 权限码 | 说明 |
|---|---|
| device:list | 设备列表 |
| device:read | 设备详情 |
| device:create | 创建设备 |
| device:update | 编辑设备 |
| device:delete | 删除设备 |
| device:unbind | 强制解绑 |
| command:send | 下发指令 |
| firmware:upload | 上传固件 |
| firmware:delete | 删除固件 |
| ota:list | OTA 查询 |
| ota:create | 创建 OTA |
| ota:cancel | 取消 OTA |
| alert:list | 告警查询 |
| alert:handle | 处理告警 |
| user:list | 用户查询 |
| user:create | 创建用户 |
| user:update | 编辑用户 |
| user:delete | 删除用户 |
| role:list | 角色查询 |
| role:create | 创建角色 |
| role:update | 编辑角色 |
| role:delete | 删除角色 |
| role:assign-permission | 分配权限 |
| permission:list | 权限查询 |
| permission:create | 创建权限 |
| permission:update | 编辑权限 |
| permission:delete | 删除权限 |
| system:config | 系统配置 |
