# mTLS 设备接入全链路排障经验（2026-12-31）

> 本文档记录从"设备 mTLS 连接 EMQX 报 unknown ca"到"全链路跑通"的完整排障过程，以及每个坑的根因和修复方案。供后续同类问题快速定位参考。

---

## 一、全链路架构回顾

```
设备(模拟器)
   │ ① HTTPS POST /api/admin/devices/{mac}/cert/issue (带 CSR + JWT)
   ▼
后端 Spring Boot (用 /opt/myapp/certs/iot-ca.key 签发设备证书)
   │ 返回 certPem
   ▼
设备
   │ ② mTLS 连接 EMQX 8884 (设备证书 + 设备私钥)
   │ ③ PUBLISH /provision/device/{mac}/register (带签名、nonce、公钥)
   ▼
EMQX (用 /opt/emqx/etc/certs/iot-ca.crt 验设备证书)
   │ ④ 转发给后端 (后端用 java-client.p12 连 8884 订阅 /provision/device/#)
   ▼
后端 DeviceRegisterServiceImpl.register()
   │ ⑤ 校验白名单、签名、nonce，生成 MQTT 凭证
   │ ⑥ PUBLISH /provision/device/{mac}/config (返回密码、LWT、心跳配置)
   ▼
设备
   │ ⑦ mTLS 连接 EMQX 8883 (设备证书 + 用户名密码)
   │ ⑧ PUBLISH device/{mac}/presence (online) + 心跳
   ▼
EMQX → 后端订阅 device/+/presence、device/+/heartbeat 等
```

---

## 二、踩坑记录（按排障顺序）

### Bug 1：设备证书 issuer 与 CA subject 顺序不一致 → EMQX unknown ca

**现象**：
```
openssl verify → error 20: unable to get local issuer certificate
EMQX 日志 → ssl_error, alert 48 (unknown ca)
```

**根因**：
- 后端代码 `DeviceCertService.java` 用 `caCert.getSubjectX500Principal().getName()` 读取 CA subject
- `getName()` 返回 RFC2253 **规范化顺序**（CN 在前）：`CN=iot-ca,O=My-IoT`
- 但 CA 证书原始 subject 是 **O 在前**：`O=My-IoT, CN=iot-ca`
- 设备证书 issuer = `CN=iot-ca,O=My-IoT`（规范化后的顺序）
- EMQX 验证时要求 issuer 和 CA subject 的 **DER 字节完全一致**（包括 RDN 顺序）
- 顺序不同 → 证书链验证失败 → unknown ca

**修复**：
```java
// 之前（错的）：返回规范化字符串，顺序被改变
X500Name issuerDn = new X500Name(caCert.getSubjectX500Principal().getName());

// 改成（对的）：直接从 DER 字节构造，保持原始顺序
X500Name issuerDn = X500Name.getInstance(
    caCert.getSubjectX500Principal().getEncoded()
);
```

**经验**：
- X.509 的 Subject 是**有序的 RDN 序列**，不是集合
- `getName()` 返回规范化格式，**会改变顺序**
- 要保持原始顺序，必须用 `getEncoded()` 读 DER 字节

---

### Bug 2：CA 私钥格式不兼容（SEC1 vs PKCS#8）

**现象**：
```
后端签发证书失败：无法解析 CA 私钥：/opt/myapp/certs/iot-ca.key
```

**根因**：
- `openssl ecparam -genkey` 生成的 EC 私钥是 **SEC1 格式**（`BEGIN EC PRIVATE KEY`）
- Java/BouncyCastle 的 `PEMParser` 只识别 **PKCS#8 格式**（`BEGIN PRIVATE KEY`）
- 两种格式的 DER 结构不同，不能直接解析

**修复**：
```bash
# 转换 SEC1 → PKCS#8
openssl pkcs8 -topk8 -nocrypt -in iot-ca.key -out iot-ca-pkcs8.key
mv iot-ca-pkcs8.key iot-ca.key
```

**经验**：
- 用 `openssl ecparam` 生成的 EC 私钥默认是 SEC1 格式
- Java 加载 EC 私钥必须用 PKCS#8（`PrivateKeyInfo`）
- 或者后端代码同时兼容两种格式（`PEMKeyPair` + `PrivateKeyInfo`）

---

### Bug 3：EMQX 5.x 运行时配置缓存

**现象**：
- 修改 `/opt/emqx/etc/emqx.conf` 后重启 EMQX
- 但配置不生效（还是旧配置在跑）

**根因**：
- EMQX 5.x 启动时把配置缓存到 `/opt/emqx/data/configs/app.*.config`
- 重启时优先读缓存，不读 `emqx.conf`
- 只 `systemctl restart emqx` 不够，缓存还在

**修复**：
```bash
# 清缓存 + 重启（必须）
rm -f /opt/emqx/data/configs/app*config
systemctl restart emqx
```

**经验**：
- EMQX 5.x 配置变更后必须清缓存目录
- 验证缓存是否生效：改配置后如果行为没变，先清 `/opt/emqx/data/configs/`

---

### Bug 4：EMQX 监听器内不能嵌套 authorization 配置

**现象**：
```
failed_to_check_schema: emqx_conf_schema
unknown_fields: "authorization" at "listeners.ssl.provision"
```

**根因**：
- EMQX 5.x 的 `authorization` 是**全局配置**，不能放在单个监听器 `listeners.ssl.provision` 下面
- 错误地在监听器的 `ssl_options` 外层加了 `authorization { no_match = allow }`

**修复**：
- 删掉监听器内的 `authorization` 嵌套
- ACL 规则写在 `/opt/emqx/etc/acl.conf` 文件里
- 全局 `authorization` 配置在 `emqx.conf` 根节点

**经验**：
- EMQX 5.x 配置 schema 严格，字段位置不对直接拒绝启动
- 改配置后如果报 `unknown_fields`，先查文档确认字段位置

---

### Bug 5：Java TLS 版本与 EMQX 5.7 不匹配

**现象**：
```
后端 Paho 连接失败：
javax.net.ssl.SSLHandshakeException: (insufficient_security) Received fatal alert: insufficient_security
```

**根因**：
- 后端代码 `MqttTlsConstants.TLS_PROTOCOL = "TLSv1.2"`
- EMQX 5.7.0 默认只接受 TLSv1.3
- Java 用 TLSv1.2 握手 → EMQX 拒绝 → `insufficient_security`

**修复**：
```java
// 之前（错的）：强制 TLSv1.2
public static final String TLS_PROTOCOL = "TLSv1.2";

// 改成（对的）：自动协商最高版本
public static final String TLS_PROTOCOL = "TLS";
```

**经验**：
- EMQX 5.x 默认要求 TLS 1.3，不再支持 TLS 1.2
- 用 `"TLS"` 而不是 `"TLSv1.2"`，让 Java 自动协商
- Paho 的 `MqttPahoMessageDrivenChannelAdapter` 连接失败时**默认不打 ERROR 日志**，需要开 DEBUG：
  ```
  LOGGING_LEVEL_ORG_ECLIPSE_PAHO=DEBUG
  LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_INTEGRATION_MQTT=DEBUG
  ```

---

### Bug 6：dev 环境证书路径拼接错误

**现象**：
```
CA 配置校验失败：path=D:\data\...\web-module/web-module/src/main/resources/certs/iot-ca.crt
```

**根因**：
- `application-dev.yml` 配置：`ca-cert-path: ${user.dir}/web-module/src/main/resources/certs/iot-ca.crt`
- `${user.dir}` 在 IDEA 里是 `D:\data\c_code\Java\WM_LAOHUA\web-module`
- 再拼 `/web-module/src/...` 导致路径重复

**修复**：
```yaml
# 之前（错的）
ca-cert-path: ${user.dir}/web-module/src/main/resources/certs/iot-ca.crt

# 改成（对的）：classpath 相对路径
ca-cert-path: certs/iot-ca.crt
```

**经验**：
- dev 环境用 classpath 相对路径（`certs/iot-ca.crt`）
- prod 环境用 Linux 绝对路径（`/opt/myapp/certs/iot-ca.crt`）
- `CertResourceUtils.openStream()` 自动识别两种格式：
  - `/` 开头 → FileSystemResource（绝对路径）
  - `D:/` 或 `D:\` 开头 → FileSystemResource（Windows 绝对路径）
  - 其他 → ClassPathResource（classpath 相对路径）

---

### Bug 7：device_cert 表唯一键冲突导致事务回滚

**现象**：
```
创建设备失败：Duplicate entry 'B4BFE90CDBA0' for key 'uk_device'
```

**根因**：
- 设备重新创建时 `device_cert` 表已有旧记录
- 无脑 `insert` 导致唯一键冲突
- 整个事务回滚，设备和白名单都没创建成功

**修复**：
```java
// 之前（错的）：无脑 insert
deviceCertMapper.insert(new DeviceCert());

// 改成（对的）：upsert 逻辑
DeviceCert existing = deviceCertMapper.selectByDeviceId(mac);
if (existing != null) {
    // 重置为 PENDING_CERT 状态
    existing.setStatus("PENDING_CERT");
    existing.setSerialNumber(null);
    existing.setCertPem(null);
    deviceCertMapper.updateByDeviceId(existing);
} else {
    deviceCertMapper.insert(new DeviceCert());
}
```

**经验**：
- 重新创建设备时必须用 upsert 逻辑
- `device_cert` 表 `serial_number`、`cert_pem`、`valid_from`、`valid_to` 字段必须可空，适配 PENDING_CERT 状态

---

### Bug 8：证书体系不一致（后端 CA ≠ EMQX 信任 CA ≠ 设备端验证 CA）

**现象**：
- 设备证书能被后端签发
- 但 EMQX 拒绝（unknown ca）
- 或设备能连 EMQX 但无法验证服务器证书

**根因**：
- 三套证书各自独立，签发者不同
- 后端用旧 CA 签发，EMQX 用新 CA 验证 → 不匹配

**修复**：
```
重新生成全套自洽证书：
1. 根 CA（iot-ca.crt + iot-ca.key）
2. EMQX 服务器证书（emqx-server.crt + .key，含 SAN IP:120.25.222.241）
3. 后端 Java 客户端证书（java-client.crt + .key + .p12）
4. 所有证书都由同一根 CA 签发
```

**验证**：
```bash
# 三处 CA 指纹必须一致
openssl x509 -in iot-ca.crt -noout -fingerprint -sha256
```

**经验**：
- 证书体系三要素必须统一：
  1. 后端签发设备证书用的 CA
  2. EMQX 验证设备证书信任的 CA
  3. 设备验证 EMQX 服务器证书信任的 CA
- 任何一处不匹配都会导致 mTLS 失败

---

## 三、关键诊断命令速查

### 1. 验证证书链
```bash
# 设备证书能否被 CA 验证
openssl verify -CAfile iot-ca.crt device.crt

# 看证书 issuer/subject
openssl x509 -in device.crt -noout -issuer -subject -dates

# 看证书指纹
openssl x509 -in iot-ca.crt -noout -fingerprint -sha256
```

### 2. 测试 mTLS 连接
```bash
# 用设备证书连 EMQX 8884
openssl s_client -connect 120.25.222.241:8884 \
  -cert device.crt -key device.key \
  -CAfile iot-ca.crt -brief
```

### 3. 看 EMQX 监听器状态
```bash
/opt/emqx/bin/emqx_ctl listeners | grep -A 8 "provision"
/opt/emqx/bin/emqx_ctl clients list
```

### 4. 看后端 Paho 连接日志
```bash
# 开 DEBUG 后看日志
grep -i "paho\|connect\|error\|exception\|insufficient" /var/log/my/webmodule.log | tail -20
```

### 5. 转换私钥格式
```bash
# SEC1 (BEGIN EC PRIVATE KEY) → PKCS#8 (BEGIN PRIVATE KEY)
openssl pkcs8 -topk8 -nocrypt -in iot-ca.key -out iot-ca-pkcs8.key
```

---

## 四、修复后的核心代码变更

### 1. DeviceCertService.java（issuer 顺序修复）
```java
// 保持 CA subject 的原始 DER 顺序，避免 getName() 规范化导致顺序改变
X500Name issuerDn = X500Name.getInstance(
    caCert.getSubjectX500Principal().getEncoded()
);
```

### 2. MqttTlsConstants.java（TLS 版本修复）
```java
// 用 "TLS" 自动协商，兼容 EMQX 5.x 的 TLS 1.3 要求
public static final String TLS_PROTOCOL = "TLS";
```

### 3. 新增启动期校验 CaConfigValidator
- 校验 CA 证书可解析、私钥可解析、密钥对匹配、CN 一致、未过期、BasicConstraints
- 校验失败抛 `CertConfigException`，应用拒绝启动

---

## 五、最终成功验证

```
✅ CSR 签发成功 serial=1a2cc5297fd
✅ mTLS 8884 握手通过
✅ 设备 publish 注册请求
✅ 后端返回注册凭证（密码 dN3xwufti2uNm9xq）
✅ 设备连接 8883 运行端口
✅ presence/online 上报成功
✅ 心跳线程启动（每 30 秒）
```
