"""
一键生成模拟设备的全套材料（与设备注册流程配套）。

输出：
- <out>/<MAC>.key       设备 ECC 私钥
- <out>/<MAC>.crt       由 iot-ca 签发的设备证书（CN=<MAC>），EMQX 可直接验过
- <out>/whitelist.sql   插入 device_whitelist 的 SQL（后端白名单校验通过）

依赖：
    pip install cryptography

用法：
    python device_cert_setup.py \
        --mac B4BFE90CDBA1 \
        --out D:/data/mqtt_auth_key/mock \
        --ca-cert D:/data/mqtt_auth_key/server_key/iot-ca.crt \
        --ca-key  D:/data/mqtt_auth_key/server_key/iot-ca.key
"""

import argparse
import os
from datetime import datetime, timedelta, timezone

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import NameOID


def main():
    parser = argparse.ArgumentParser(description="用 iot-ca 签发模拟设备证书")
    parser.add_argument("--mac", required=True, help="12 位十六进制 MAC，将作为 CN")
    parser.add_argument("--out", required=True, help="输出目录")
    parser.add_argument("--ca-cert", required=True, help="iot-ca.crt 路径（EMQX 用的 CA）")
    parser.add_argument("--ca-key", required=True, help="iot-ca.key 路径（CA 私钥，用于签发设备证书）")
    args = parser.parse_args()
    os.makedirs(args.out, exist_ok=True)

    # 1. 加载 iot-ca
    with open(args.ca_cert, "rb") as f:
        ca_cert = x509.load_pem_x509_certificate(f.read())
    with open(args.ca_key, "rb") as f:
        ca_key = serialization.load_pem_private_key(f.read(), password=None)

    # 2. 设备私钥
    device_key = ec.generate_private_key(ec.SECP256R1())
    key_path = os.path.join(args.out, f"{args.mac}.key")
    with open(key_path, "wb") as f:
        f.write(device_key.private_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PrivateFormat.PKCS8,
            encryption_algorithm=serialization.NoEncryption(),
        ))

    # 3. 设备证书：CN=<MAC>，issuer=iot-ca（EMQX 用 iot-ca 验签即可通过）
    subject = x509.Name([
        x509.NameAttribute(NameOID.COMMON_NAME, args.mac),
        x509.NameAttribute(NameOID.ORGANIZATION_NAME, "WM-LAOHUA-MOCK"),
    ])

    cert = (
        x509.CertificateBuilder()
        .subject_name(subject)
        .issuer_name(ca_cert.subject)
        .public_key(device_key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(datetime.now(timezone.utc) - timedelta(days=1))
        .not_valid_after(datetime.now(timezone.utc) + timedelta(days=3650))
        .add_extension(x509.SubjectKeyIdentifier.from_public_key(device_key.public_key()), critical=False)
        .add_extension(x509.AuthorityKeyIdentifier.from_issuer_public_key(ca_key.public_key()), critical=False)
        .sign(ca_key, hashes.SHA256())
    )

    crt_path = os.path.join(args.out, f"{args.mac}.crt")
    with open(crt_path, "wb") as f:
        f.write(cert.public_bytes(serialization.Encoding.PEM))

    # 4. 白名单 SQL
    sql_path = os.path.join(args.out, "whitelist.sql")
    with open(sql_path, "w", encoding="utf-8") as f:
        f.write(
            f"-- 模拟设备白名单：把 MAC 写入 device_whitelist，后端才允许注册\n"
            f"INSERT INTO device_whitelist (device_mac, product, enabled, create_time)\n"
            f"VALUES ('{args.mac}', 'SmartHome-v1', 1, NOW(3))\n"
            f"ON DUPLICATE KEY UPDATE product = VALUES(product), enabled = 1;\n"
        )

    print("=" * 60)
    print(f"设备 MAC: {args.mac}")
    print(f"签发 CA: {ca_cert.subject.rfc4514_string()}")
    print(f"私钥:    {key_path}")
    print(f"证书:    {crt_path}")
    print(f"白名单:  {sql_path}  (执行该 SQL 后设备才允许注册)")
    print("=" * 60)
    print("下一步运行：")
    print(f"  python device_simulator.py \\")
    print(f"      --mac {args.mac} \\")
    print(f"      --ca {args.ca_cert.replace(os.sep, '/')} \\")
    print(f"      --cert {crt_path.replace(os.sep, '/')} \\")
    print(f"      --key  {key_path.replace(os.sep, '/')}")


if __name__ == "__main__":
    main()
