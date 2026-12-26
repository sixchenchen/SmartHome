"""
模拟设备完整生命周期（与后端 8884/8883 mTLS 链路一致）。

流程：
1. 用客户端证书（CN=MAC）连 8884（仅 mTLS，不再使用用户名密码）
2. 订阅 /provision/device/{mac}/config
3. 发布 /provision/device/{mac}/register（携带 ECDSA 签名）
4. 接收注册响应 → 拿到一次性 MQTT 凭据
5. 断开 8884
6. 用新凭据 + 同一张客户端证书连 8883（mTLS + MySQL 认证）
7. 设置 LWT，发布 online / heartbeat / state / sensor / event
8. 订阅 device/{mac}/command 并对每条指令回 ACK

依赖：
    pip install paho-mqtt cryptography

用法：
    python device_simulator.py \
        --mac B4BFE90CDBA1 \
        --ca D:/data/mqtt_auth_key/server_key/iot-ca.crt \
        --cert D:/data/mqtt_auth_key/server_key/B4BFE90CDBA1.crt \
        --key  D:/data/mqtt_auth_key/server_key/B4BFE90CDBA1.key \
        --host 127.0.0.1
"""

import argparse
import base64
import json
import signal
import ssl
import sys
import threading
import time
import uuid
from typing import Optional

import paho.mqtt.client as mqtt
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

# ==================== 默认配置（可被命令行覆盖） ====================
DEFAULTS = {
    "host": "127.0.0.1",
    "provision_port": 8884,
    "product": "SmartHome-v1",
    "firmware": "1.0.29",
    "chip": "ESP32",
    "hardware_version": "V1.0",
    "heartbeat_interval": 30,
    "register_timeout": 15,
}

# ==================== 运行时状态 ====================
stop_flag = threading.Event()
runtime_client: Optional[mqtt.Client] = None
heartbeat_thread: Optional[threading.Thread] = None
# 设备签名私钥（脚本随机生成，等价于设备出厂密钥）
device_private_key: Optional[ec.EllipticCurvePrivateKey] = None


# ==================== 工具函数 ====================
def now_ms() -> int:
    return int(time.time() * 1000)


def load_or_generate_private_key(key_path: Optional[str]):
    """加载磁盘私钥；没有则现场生成（仅用于测试）。"""
    global device_private_key
    if key_path:
        with open(key_path, "rb") as f:
            device_private_key = serialization.load_pem_private_key(f.read(), password=None)
        print(f"[KEY] 已加载设备私钥: {key_path}")
    else:
        device_private_key = ec.generate_private_key(ec.SECP256R1())
        print("[KEY] 现场生成测试 ECC 私钥（等价于设备出厂密钥）")
    return device_private_key


def public_key_pem() -> str:
    return device_private_key.public_key().public_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    ).decode()


def sign(device_id: str, timestamp: int, nonce: str) -> str:
    """与 Java 端一致：ECDSA-SHA256，对 `device|timestamp|nonce` 签名。"""
    sign_data = f"{device_id}|{timestamp}|{nonce}"
    signature = device_private_key.sign(sign_data.encode(), ec.ECDSA(hashes.SHA256()))
    return base64.b64encode(signature).decode()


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
            "hardware_version": DEFAULTS["hardware_version"],
            "nonce": nonce,
            "pubkey": public_key_pem(),
            "signature": sign(device_id, timestamp, nonce),
        },
    }


def tls_options(ca_cert: str, cert_file: str, key_file: str):
    """构建统一 mTLS 参数：8884、8883 都使用同一套设备证书。"""
    return dict(
        ca_certs=ca_cert,
        certfile=cert_file,
        keyfile=key_file,
        cert_reqs=ssl.CERT_REQUIRED,
        tls_version=ssl.PROTOCOL_TLS_CLIENT,
    )


# ==================== 阶段 1：注册（8884） ====================
def do_register(args) -> Optional[dict]:
    device_id = args.mac
    print(f"\n========== 阶段 1：注册（{args.host}:{args.provision_port}） ==========")
    print(f"[INFO] mTLS 客户端证书 CN={device_id}（不再使用用户名密码）")

    result = {"config": None, "done": threading.Event()}

    client = mqtt.Client(client_id=f"mock-register-{device_id}", clean_session=True)
    client.tls_set(**tls_options(args.ca, args.cert, args.key))

    def on_connect(c, userdata, flags, rc):
        if rc != 0:
            print(f"[ERR] 连接 8884 失败，返回码: {rc}")
            result["done"].set()
            return
        print("[OK] 已连接 8884")
        c.subscribe(f"/provision/device/{device_id}/config", qos=1)
        payload = build_register_payload(device_id)
        print("[OUT] 发布注册请求")
        c.publish(f"/provision/device/{device_id}/register", json.dumps(payload), qos=1)

    def on_message(c, userdata, msg):
        try:
            body = json.loads(msg.payload.decode())
            print(f"[IN] 注册响应 - {msg.topic}")
            print(json.dumps(body, ensure_ascii=False, indent=2))
            if body.get("success"):
                result["config"] = body
                print("[OK] 注册成功")
            else:
                print(f"[ERR] 注册失败: {body.get('error')} {body.get('message')}")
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


# ==================== 阶段 2：运行（8883） ====================
def start_runtime(args, config: dict):
    global runtime_client

    mqtt_cfg = config["mqtt"]
    will_cfg = config.get("will", {})
    device_id = args.mac
    host = mqtt_cfg["host"]
    port = mqtt_cfg["port"]

    print(f"========== 阶段 2：业务（{host}:{port}） ==========")
    print(f"[INFO] ClientId: {mqtt_cfg['clientId']}  Username: {mqtt_cfg['username']}")

    client = mqtt.Client(client_id=mqtt_cfg["clientId"], clean_session=True)
    # mTLS + 一次性凭据双因素
    client.tls_set(**tls_options(args.ca, args.cert, args.key))
    client.username_pw_set(mqtt_cfg["username"], mqtt_cfg["password"])

    if will_cfg:
        client.will_set(
            will_cfg.get("topic"),
            json.dumps(will_cfg.get("payload", {})),
            qos=will_cfg.get("qos", 1),
            retain=will_cfg.get("retain", False),
        )
        print(f"[LWT] 遗嘱已设置: {will_cfg.get('topic')}")

    def on_connect(c, userdata, flags, rc):
        if rc != 0:
            print(f"[ERR] 连接 8883 失败，返回码: {rc}")
            return
        print(f"[OK] 已连接 8883")
        # 订阅下行指令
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


def send_presence(client, device_id: str, presence_type: str):
    client.publish(
        f"device/{device_id}/presence",
        json.dumps({
            "device": device_id,
            "type": presence_type,
            "timestamp": now_ms(),
            "data": {"product": DEFAULTS["product"], "firmware": DEFAULTS["firmware"]},
        }),
        qos=1,
    )
    print(f"[OUT] presence/{presence_type}")


def send_state(client, device_id: str):
    client.publish(
        f"device/{device_id}/state",
        json.dumps({
            "device": device_id,
            "type": "state",
            "timestamp": now_ms(),
            "data": {"led": 1, "temperature": 25.6, "humidity": 60},
        }),
        qos=0,
    )


def send_sensor(client, device_id: str):
    client.publish(
        f"device/{device_id}/sensor",
        json.dumps({
            "device": device_id,
            "type": "sensor",
            "timestamp": now_ms(),
            "data": [{"channel": 1, "value": 3320, "unit": "mv"}],
        }),
        qos=0,
    )


def send_event(client, device_id: str):
    client.publish(
        f"device/{device_id}/event",
        json.dumps({
            "device": device_id,
            "type": "event",
            "timestamp": now_ms(),
            "data": {"event": "boot", "message": "device up"},
        }),
        qos=1,
    )


def handle_downstream(client, device_id: str, msg):
    """收到 device/{mac}/command 后回 ACK。"""
    print(f"\n[IN] 下行指令 - {msg.topic}")
    try:
        body = json.loads(msg.payload.decode())
        print(json.dumps(body, ensure_ascii=False))
        command_id = body.get("commandId")
        # 后端从 JSON 顶层取 commandId/success/message，data 只放设备状态
        ack = {
            "device": device_id,
            "commandId": command_id,
            "type": "ack",
            "success": True,
            "message": "mock device ack",
            "timestamp": now_ms(),
            "data": {"mock": True},
        }
        if command_id:
            client.publish(f"device/{device_id}/ack", json.dumps(ack), qos=1)
            print(f"[OUT] ACK - commandId={command_id}")
    except Exception as e:
        print(f"[ERR] 处理下行消息失败: {e}")


def start_heartbeat(client, device_id: str):
    global heartbeat_thread
    interval = DEFAULTS["heartbeat_interval"]

    def loop():
        seq = 0
        while not stop_flag.is_set():
            seq += 1
            try:
                client.publish(
                    f"device/{device_id}/heartbeat",
                    json.dumps({
                        "device": device_id,
                        "type": "heartbeat",
                        "timestamp": now_ms(),
                        "data": {"uptime": seq * interval, "rssi": -65},
                    }),
                    qos=0,
                )
                if seq % 5 == 0:
                    send_state(client, device_id)
                if seq % 10 == 0:
                    send_sensor(client, device_id)
            except Exception as e:
                print(f"[ERR] 心跳失败: {e}")
            stop_flag.wait(interval)

    heartbeat_thread = threading.Thread(target=loop, daemon=True)
    heartbeat_thread.start()
    print(f"[OK] 心跳线程启动（每 {interval} 秒）")


# ==================== 优雅退出 ====================
def graceful_shutdown(signum=None, frame=None):
    global runtime_client
    print("\n========== 收到退出信号 ==========")
    stop_flag.set()
    if runtime_client:
        try:
            send_presence(runtime_client, args_mac(), "offline")
            time.sleep(0.5)
            runtime_client.disconnect()
        except Exception:
            pass
    sys.exit(0)


def args_mac() -> str:
    return getattr(graceful_shutdown, "_mac", "")


# ==================== 主流程 ====================
def main():
    parser = argparse.ArgumentParser(description="模拟 ESP32 设备（mTLS 全流程）")
    parser.add_argument("--mac", required=True, help="设备 MAC（12 位十六进制），同时作为客户端证书 CN")
    parser.add_argument("--host", default=DEFAULTS["host"], help="EMQX 地址")
    parser.add_argument("--provision-port", type=int, default=DEFAULTS["provision_port"])
    parser.add_argument("--ca", required=True, help="IoT 根证书 iot-ca.crt 路径")
    parser.add_argument("--cert", required=True, help="设备客户端证书（CN=MAC）")
    parser.add_argument("--key", default=None, help="设备私钥（不填则现场生成）")
    args = parser.parse_args()
    graceful_shutdown._mac = args.mac

    signal.signal(signal.SIGINT, graceful_shutdown)
    signal.signal(signal.SIGTERM, graceful_shutdown)

    print("=" * 60)
    print(f"模拟设备: {args.mac}  Host: {args.host}")
    print("=" * 60)

    load_or_generate_private_key(args.key)

    config = do_register(args)
    if not config:
        print("[FATAL] 注册失败，退出")
        sys.exit(1)

    start_runtime(args, config)

    print("\n[INFO] 设备运行中，Ctrl+C 退出\n")
    while not stop_flag.is_set():
        time.sleep(1)


if __name__ == "__main__":
    main()
