"""
模拟一台真实设备走 CSR 流程上线（步骤 3-6）。

流程（与后端 CSR 改造后一致）：
  步骤 3：设备本地生成 EC P-256 密钥对（私钥永不出设备）
  步骤 4：设备生成 CSR（CN=MAC）→ HTTP 提交后端签发 → 拿回 certPem
          （后端只签证书，不接触私钥）
  步骤 5：用刚拿到的证书连 8884（mTLS + EC 签名注册）→ 拿运行用户名密码
  步骤 6：切 8883（mTLS + 密码）→ 发 presence=online / heartbeat / state / sensor
          → 订阅 command 并回 ACK

之后由人工走步骤 7：用 bindCode 调 POST /api/user/devices/bind 绑定。

依赖：
    pip install paho-mqtt cryptography

用法（先让管理员在后台创建设备，拿到 bindCode；再拿管理员 JWT 给本脚本）：
    python device_onboarding_simulator.py \
        --mac B4BFE90CDBA1 \
        --host 127.0.0.1 \
        --api-base http://127.0.0.1:8080 \
        --token <管理员JWT> \
        --ca D:/data/mqtt_auth_key/server_key/iot-ca.crt
"""

import argparse
import base64
import json
import os
import signal
import ssl
import sys
import tempfile
import threading
import time
import urllib.request
import uuid
from typing import Optional

import paho.mqtt.client as mqtt
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509 import CertificateSigningRequestBuilder, NameOID
from cryptography import x509

# ==================== 默认配置 ====================
DEFAULTS = {
    "provision_port": 8884,
    "product": "SmartHome-v1",
    "firmware": "1.0.29",
    "chip": "ESP32",
    "heartbeat_interval": 30,
    "register_timeout": 15,
}

stop_flag = threading.Event()
runtime_client: Optional[mqtt.Client] = None
# 设备私钥（步骤 3 现场生成，等价于设备出厂密钥）
device_private_key: Optional[ec.EllipticCurvePrivateKey] = None


def now_ms() -> int:
    return int(time.time() * 1000)


# ==================== 步骤 3：生成 EC 密钥对 ====================
def generate_device_key():
    global device_private_key
    device_private_key = ec.generate_private_key(ec.SECP256R1())
    print("[步骤3] 已现场生成设备 EC P-256 密钥对（私钥永不出设备）")
    return device_private_key


def private_key_pem() -> bytes:
    return device_private_key.private_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PrivateFormat.PKCS8,
        encryption_algorithm=serialization.NoEncryption(),
    )


# ==================== 步骤 4：生成 CSR 并提交后端签发 ====================
def build_csr(mac: str) -> bytes:
    csr = (
        x509.CertificateSigningRequestBuilder()
        .subject_name(x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, mac)]))
        .sign(device_private_key, hashes.SHA256())
    )
    return csr.public_bytes(serialization.Encoding.PEM)


def submit_csr_to_backend(api_base: str, token: str, mac: str, csr_pem: bytes) -> str:
    """HTTP POST /api/admin/devices/{mac}/cert/issue，返回 certPem。"""
    url = f"{api_base.rstrip('/')}/api/admin/devices/{mac}/cert/issue"
    body = json.dumps({"csrPem": csr_pem.decode()}).encode()
    req = urllib.request.Request(
        url,
        data=body,
        headers={
            "Authorization": f"Bearer {token}",
            "Content-Type": "application/json",
        },
        method="POST",
    )
    print(f"[步骤4] 提交 CSR 到后端: {url}")
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            payload = json.loads(resp.read().decode())
    except Exception as e:
        raise RuntimeError(f"提交 CSR 失败: {e}")

    if payload.get("code") != 200:
        raise RuntimeError(f"后端签发失败: {payload.get('message')}")

    data = payload["data"]
    print(f"[步骤4] 后端签发成功 - serial={data.get('serialNumber')}, "
          f"validTo={data.get('validTo')}, status={data.get('status')}")
    return data["certPem"]


def write_temp_material(mac: str, cert_pem: str):
    """把证书+私钥写到临时文件（mTLS 需要文件形式）。"""
    out_dir = os.path.join(tempfile.gettempdir(), "wm_device_sim")
    os.makedirs(out_dir, exist_ok=True)
    cert_path = os.path.join(out_dir, f"{mac}.crt")
    key_path = os.path.join(out_dir, f"{mac}.key")
    with open(cert_path, "w", encoding="utf-8") as f:
        f.write(cert_pem)
    with open(key_path, "wb") as f:
        f.write(private_key_pem())
    print(f"[步骤4] 证书已写入: {cert_path}")
    print(f"[步骤4] 私钥已写入: {key_path}")
    return cert_path, key_path


# ==================== 注册签名（与 Java 端一致） ====================
def sign(device_id: str, timestamp: int, nonce: str) -> str:
    sign_data = f"{device_id}|{timestamp}|{nonce}"
    signature = device_private_key.sign(sign_data.encode(), ec.ECDSA(hashes.SHA256()))
    return base64.b64encode(signature).decode()


def public_key_pem() -> str:
    return device_private_key.public_key().public_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    ).decode()


def build_register_payload(device_id: str) -> dict:
    timestamp = now_ms()
    nonce = str(uuid.uuid4())
    return {
        "device": device_id,
        "type": "register",
        "timestamp": timestamp,
        "data": {
            "product": DEFAULTS["product"],
            "firmware": DEFAULTS["firmware"],
            "chip": DEFAULTS["chip"],
            "nonce": nonce,
            "pubkey": public_key_pem(),
            "signature": sign(device_id, timestamp, nonce),
        },
    }


def tls_options(ca_cert: str, cert_file: str, key_file: str):
    return dict(
        ca_certs=ca_cert,
        certfile=cert_file,
        keyfile=key_file,
        cert_reqs=ssl.CERT_REQUIRED,
        tls_version=ssl.PROTOCOL_TLS_CLIENT,
    )


# ==================== 步骤 5：注册（8884） ====================
def do_register(args, tls) -> Optional[dict]:
    device_id = args.mac
    print(f"\n========== 步骤5：注册（{args.host}:{args.provision_port}） ==========")
    result = {"config": None, "done": threading.Event()}

    client = mqtt.Client(client_id=f"onboard-{device_id}", clean_session=True)
    client.tls_set(**tls)

    def on_connect(c, userdata, flags, rc):
        if rc != 0:
            print(f"[ERR] 连接 8884 失败，返回码: {rc}")
            result["done"].set()
            return
        print("[OK] 已连接 8884")
        c.subscribe(f"/provision/device/{device_id}/config", qos=1)
        c.publish(f"/provision/device/{device_id}/register",
                  json.dumps(build_register_payload(device_id)), qos=1)
        print("[OUT] 已发布注册请求")

    def on_message(c, userdata, msg):
        try:
            body = json.loads(msg.payload.decode())
            print(f"[IN] 注册响应 - {msg.topic}")
            print(json.dumps(body, ensure_ascii=False, indent=2))
            # 兼容两种响应包装：{code:0,data:{mqtt:{...}}} 或 {success:true,mqtt:{...}}
            data = body.get("data", body)
            if body.get("code") == 0 or body.get("success"):
                result["config"] = data
                print("[OK] 注册成功")
            else:
                print(f"[ERR] 注册失败: {body.get('message')}")
        except Exception as e:
            print(f"[ERR] 解析注册响应失败: {e}")
        finally:
            result["done"].set()

    client.on_connect = on_connect
    client.on_message = on_message
    client.connect(args.host, args.provision_port, keepalive=60)
    client.loop_start()
    if not result["done"].wait(timeout=DEFAULTS["register_timeout"]):
        print("[ERR] 注册超时")
    client.loop_stop()
    client.disconnect()
    print("[INFO] 已断开 8884\n")
    return result["config"]


# ==================== 步骤 6：运行（8883） ====================
def start_runtime(args, tls, config: dict):
    global runtime_client
    mqtt_cfg = config["mqtt"]
    will_cfg = config.get("will", {})
    device_id = args.mac
    host, port = mqtt_cfg["host"], mqtt_cfg["port"]

    print(f"========== 步骤6：业务运行（{host}:{port}） ==========")
    print(f"[INFO] ClientId={mqtt_cfg['clientId']}  Username={mqtt_cfg['username']}")

    client = mqtt.Client(client_id=mqtt_cfg["clientId"], clean_session=True)
    client.tls_set(**tls)
    client.username_pw_set(mqtt_cfg["username"], mqtt_cfg["password"])

    if will_cfg:
        client.will_set(
            will_cfg.get("topic"), json.dumps(will_cfg.get("payload", {})),
            qos=will_cfg.get("qos", 1), retain=will_cfg.get("retain", False),
        )

    def on_connect(c, userdata, flags, rc):
        if rc != 0:
            print(f"[ERR] 连接 8883 失败，返回码: {rc}")
            return
        print("[OK] 已连接 8883")
        c.subscribe(f"device/{device_id}/command", qos=1)
        send_presence(c, device_id, "online")
        start_heartbeat(c, device_id)

    def on_message(c, userdata, msg):
        handle_downstream(c, device_id, msg)

    client.on_connect = on_connect
    client.on_message = on_message
    client.connect(host, port, keepalive=mqtt_cfg.get("keepAlive", 60))
    client.loop_start()
    runtime_client = client


def send_presence(client, device_id, presence_type):
    client.publish(f"device/{device_id}/presence", json.dumps({
        "device": device_id, "type": presence_type, "timestamp": now_ms(),
        "data": {"product": DEFAULTS["product"], "firmware": DEFAULTS["firmware"]},
    }), qos=1)
    print(f"[OUT] presence/{presence_type}")


def send_state(client, device_id):
    client.publish(f"device/{device_id}/state", json.dumps({
        "device": device_id, "type": "state", "timestamp": now_ms(),
        "data": {"led": 1, "temperature": 25.6},
    }), qos=0)


def send_sensor(client, device_id):
    client.publish(f"device/{device_id}/sensor", json.dumps({
        "device": device_id, "type": "sensor", "timestamp": now_ms(),
        "data": [{"channel": 1, "value": 3320, "unit": "mv"}],
    }), qos=0)


def handle_downstream(client, device_id, msg):
    print(f"\n[IN] 下行指令 - {msg.topic}")
    try:
        body = json.loads(msg.payload.decode())
        print(json.dumps(body, ensure_ascii=False))
        command_id = body.get("commandId")
        ack = {
            "device": device_id, "commandId": command_id, "type": "ack",
            "success": True, "message": "device ack", "timestamp": now_ms(),
            "data": {"ok": True},
        }
        if command_id:
            client.publish(f"device/{device_id}/ack", json.dumps(ack), qos=1)
            print(f"[OUT] ACK - commandId={command_id}")
    except Exception as e:
        print(f"[ERR] 处理下行消息失败: {e}")


def start_heartbeat(client, device_id):
    interval = DEFAULTS["heartbeat_interval"]

    def loop():
        seq = 0
        while not stop_flag.is_set():
            seq += 1
            try:
                client.publish(f"device/{device_id}/heartbeat", json.dumps({
                    "device": device_id, "type": "heartbeat", "timestamp": now_ms(),
                    "data": {"uptime": seq * interval, "rssi": -65},
                }), qos=0)
                if seq % 5 == 0:
                    send_state(client, device_id)
                if seq % 10 == 0:
                    send_sensor(client, device_id)
            except Exception as e:
                print(f"[ERR] 心跳失败: {e}")
            stop_flag.wait(interval)

    threading.Thread(target=loop, daemon=True).start()
    print(f"[OK] 心跳线程启动（每 {interval} 秒）")


def graceful_shutdown(signum=None, frame=None):
    print("\n========== 退出 ==========")
    stop_flag.set()
    if runtime_client:
        try:
            send_presence(runtime_client, getattr(graceful_shutdown, "_mac", ""), "offline")
            time.sleep(0.5)
            runtime_client.disconnect()
        except Exception:
            pass
    sys.exit(0)


def main():
    parser = argparse.ArgumentParser(description="模拟设备 CSR 流程上线（步骤3-6）")
    parser.add_argument("--mac", required=True, help="设备 MAC（12 位大写 hex）")
    parser.add_argument("--host", default="127.0.0.1", help="EMQX 地址")
    parser.add_argument("--provision-port", type=int, default=DEFAULTS["provision_port"])
    parser.add_argument("--api-base", default="http://127.0.0.1:8080", help="后端 HTTP 地址")
    parser.add_argument("--token", required=True, help="管理员 JWT（用于提交 CSR 签发）")
    parser.add_argument("--ca", required=True, help="iot-ca.crt 路径")
    args = parser.parse_args()
    graceful_shutdown._mac = args.mac

    signal.signal(signal.SIGINT, graceful_shutdown)
    signal.signal(signal.SIGTERM, graceful_shutdown)

    print("=" * 60)
    print(f"模拟设备: {args.mac}  EMQX: {args.host}")
    print("=" * 60)

    # 步骤 3：生成密钥对
    generate_device_key()

    # 步骤 4：生成 CSR → 提交后端签发 → 写临时证书文件
    csr_pem = build_csr(args.mac)
    cert_pem = submit_csr_to_backend(args.api_base, args.token, args.mac, csr_pem)
    cert_path, key_path = write_temp_material(args.mac, cert_pem)
    tls = tls_options(args.ca, cert_path, key_path)

    # 步骤 5：8884 注册
    config = do_register(args, tls)
    if not config:
        print("[FATAL] 注册失败，退出（请先确认设备已在后台创建且白名单 enabled）")
        sys.exit(1)

    # 步骤 6：8883 运行
    start_runtime(args, tls, config)

    print("\n[INFO] 设备运行中。现在可手动走步骤7：")
    print(f"       POST {args.api_base}/api/user/devices/bind")
    print(f'       {{"deviceId":"{args.mac}","bindCode":"<管理员创建时拿到的绑定码>"}}')
    print("       Ctrl+C 退出\n")
    while not stop_flag.is_set():
        time.sleep(1)


if __name__ == "__main__":
    main()
