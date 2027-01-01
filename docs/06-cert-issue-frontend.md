# 设备证书签发 - 前端对接文档

> 版本：v1.0　更新日期：2026-12-30
> 适用读者：前端开发工程师（管理后台）
> 后端接口已实现，前端只需按本文对接即可，**无需后端再改代码**。

---

## 1. 这个页面是干嘛的

管理员在后台给设备签发证书。**设备本身不登录、不参与**，整个流程是：

```
硬件工程师（设备厂商）给你一个 .csr 文件
        │
        ▼
你在后台【设备详情页】上传这个 CSR 文件
        │
        ▼
点击【签发证书】按钮
        │
        ▼
后端签发，返回设备证书 certPem
        │
        ▼
你把这个证书下载 / 复制，发回给硬件工程师烧进设备
```

**前端要做的，就是一个"上传 CSR → 点签发 → 展示并下载证书"的小功能。**

---

## 2. 前置说明（重要，避免误解）

| 概念 | 说明 |
|---|---|
| CSR 文件是什么 | 设备固件生成的证书请求文件，后缀 `.csr`，文本格式，内容是 `-----BEGIN CERTIFICATE REQUEST-----...` |
| 谁生成 CSR | 设备固件/硬件工程师生成，**不是前端生成**。前端只是"代为上传" |
| 前端要不要生成密钥对 | **不要**。私钥永远在设备里，前端从头到尾不碰私钥 |
| 证书从哪来 | 后端用 CA 签发后返回，前端只负责展示和下载 |
| 设备 MAC 从哪来 | 设备列表里已有（`deviceId` 字段），上传 CSR 时带上 |

---

## 3. 交互流程（前端页面设计建议）

### 3.1 入口位置

在【设备列表】→【设备详情页】里加一个"证书管理"区块。

### 3.2 页面状态（按设备证书状态显示）

| 设备证书状态 | 页面显示 |
|---|---|
| `PENDING_CERT`（待签发） | 显示"上传 CSR 签发证书"按钮 + 文件选择框 |
| `CERT_ISSUED`（已签发） | 显示证书信息 + "下载证书"按钮 + "重新签发"按钮（慎用） |
| `REVOKED`（已吊销） | 显示"已吊销"红色提示 + "重新签发"按钮 |

### 3.3 交互步骤

```
① 管理员点【选择文件】→ 选中 xxx.csr 文件
        │
② 前端读取文件文本内容（FileReader）
        │
③ 点【签发证书】
        │
④ 调接口 POST /api/admin/devices/{mac}/cert/issue
        │
⑤ loading，等待返回 certPem
        │
⑥ 展示证书信息（序列号、有效期）+ 【下载证书】按钮
```

---

## 4. 接口定义

### 4.1 上传 CSR 并签发证书

```
POST /api/admin/devices/{mac}/cert/issue
```

**Header**：

| Header | 值 | 说明 |
|---|---|---|
| `Authorization` | `Bearer <JWT>` | 复用后台登录 token |
| `Content-Type` | `application/json` | |

**Path 参数**：

| 参数 | 类型 | 说明 |
|---|---|---|
| `mac` | string | 设备 MAC，12 位大写 hex，如 `B4BFE90CDBA1` |

**Request Body**（JSON）：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `csrPem` | string | 是 | CSR 文件的**完整文本内容**（含 BEGIN/END 行） |

**请求示例**：

```json
{
  "csrPem": "-----BEGIN CERTIFICATE REQUEST-----\nMIIB...（文件全文）...\n-----END CERTIFICATE REQUEST-----"
}
```

> 注意：前端用 FileReader 读 `.csr` 文件时，换行符保持原样即可，直接作为字符串传入。

**Response Body**（成功，统一包装 `ApiResponse`）：

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "deviceId": "B4BFE90CDBA1",
    "certPem": "-----BEGIN CERTIFICATE-----\nMIID...（签发后的证书）...\n-----END CERTIFICATE-----",
    "serialNumber": "1a2bc383a1f",
    "validFrom": "2026-12-29T18:35:31",
    "validTo": "2028-01-29T18:35:31",
    "status": "CERT_ISSUED"
  }
}
```

**data 字段说明**：

| 字段 | 类型 | 说明 |
|---|---|---|
| `deviceId` | string | 设备 MAC |
| `certPem` | string | **签发好的设备证书**（就是要下载给硬件工程师的那个） |
| `serialNumber` | string | 证书序列号（唯一） |
| `validFrom` | string | 生效时间 `yyyy-MM-ddTHH:mm:ss` |
| `validTo` | string | 失效时间（约 397 天后） |
| `status` | string | 固定 `CERT_ISSUED` |

### 4.2 失败响应

| HTTP / code | message | 前端处理 |
|---|---|---|
| `code=400` | `CSR CN 与设备 MAC 不一致` | 提示"上传的 CSR 不是给这台设备的，请核对 MAC" |
| `code=400` | `CSR 签名校验失败` | 提示"CSR 文件损坏或被篡改" |
| `code=400` | `MAC 格式非法` | 提示设备 MAC 不对 |
| `code=401` | 未登录 | 跳登录页 |
| `code=403` | 无权限 | 提示"无签发权限" |
| `code=500` | 证书签发失败：xxx | 提示后端错误，展示 message |

统一响应结构（所有接口通用）：

```json
{ "code": 200, "message": "...", "data": {...}, "timestamp": "..." }
```

---

## 5. 前端实现要点

### 5.1 读取 CSR 文件（关键）

```javascript
// 用户选中 .csr 文件后
const handleFileUpload = (e) => {
  const file = e.target.files[0];
  const reader = new FileReader();
  reader.onload = () => {
    // reader.result 就是 csrPem 文本
    setCsrPem(reader.result);
  };
  reader.readAsText(file);   // 注意是 readAsText，不是 readAsDataURL
};
```

### 5.2 调用签发接口

```javascript
const issueCert = async (mac, csrPem) => {
  const res = await fetch(`/api/admin/devices/${mac}/cert/issue`, {
    method: 'POST',
    headers: {
      'Authorization': `Bearer ${getToken()}`,
      'Content-Type': 'application/json'
    },
    body: JSON.stringify({ csrPem })
  });
  const json = await res.json();
  if (json.code === 200) {
    setCertInfo(json.data);      // 展示证书
  } else {
    alert(json.message);         // 展示错误
  }
};
```

### 5.3 下载证书（certPem 存成 .crt 文件）

```javascript
const downloadCert = (certPem, mac) => {
  const blob = new Blob([certPem], { type: 'application/x-pem-file' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = `${mac}.crt`;      // 文件名用设备 MAC，如 B4BFE90CDBA1.crt
  a.click();
  URL.revokeObjectURL(url);
};
```

> 下载下来的 `B4BFE90CDBA1.crt` 就是要发给硬件工程师烧进设备的证书。

### 5.4 证书信息展示

签发成功后，建议展示：

```
设备 MAC:    B4BFE90CDBA1
证书序列号:  1a2bc383a1f
生效时间:    2026-12-29 18:35:31
失效时间:    2028-01-29 18:35:31
状态:        已签发 [CERT_ISSUED]

[下载证书 B4BFE90CDBA1.crt]   [复制证书文本]
```

---

## 6. 完整流程图

```
硬件工程师                          你的后台前端                    后端
   │                                  │                            │
   │  给你 .csr 文件                   │                            │
   ├──────────────────────────────►   │                            │
   │                                  │                            │
   │                                  │  选择 CSR 文件（FileReader）│
   │                                  │                            │
   │                                  │  POST /cert/issue          │
   │                                  ├──────────────────────────► │
   │                                  │                            │ 校验CSR、签证书
   │                                  │  ◄──── certPem ───────────  │
   │                                  │                            │
   │                                  │  展示证书 + 下载 .crt       │
   │                                  │                            │
   │  ◄──── 你发回 .crt 文件 ──────── │                            │
   │                                  │                            │
   │  烧进设备固件                     │                            │
```

---

## 7. 待确认 / 注意事项

1. **CSR 校验失败的提示**：`code=400` 的各种 message 已在 4.2 列出，前端直接透传展示即可，不用自己编文案。
2. **是否要做"证书列表查询接口"**：目前本文只给了"签发"接口。如果前端要在设备详情页**回显**已签发的证书信息，需要后端补一个"按 MAC 查证书"的接口（当前【待确认】，如需要请告知，后端再加 `GET /api/admin/devices/{mac}/cert`）。
3. **吊销/重新签发**：本轮未做，后续若需要再加 `POST /cert/revoke`。
4. **文件大小限制**：CSR 是纯文本，很小（< 2KB），无需担心上传体积。
5. **私钥安全**：前端**永远不会拿到设备私钥**，只拿到 certPem（证书）。下载的 .crt 可以直接发给硬件工程师，无敏感风险。
