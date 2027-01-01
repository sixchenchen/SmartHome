package com.my.commonmodule.constants;

/**
 * MQTT TLS 相关常量
 */
public final class MqttTlsConstants {

    private MqttTlsConstants() {}

    /** SSL URI 模板: ssl://host:port */
    public static final String SSL_URI_TEMPLATE = "ssl://%s:%d";

    /** SSL 协议版本（使用 "TLS" 让 Java 自动协商最高版本，EMQX 5.x 默认要求 TLSv1.3） */
    public static final String TLS_PROTOCOL = "TLS";

    /** KeyStore 类型（客户端身份证书） */
    public static final String KEYSTORE_TYPE_PKCS12 = "PKCS12";

    /** 证书工厂类型（CA 根证书） */
    public static final String CERT_FACTORY_TYPE_X509 = "X.509";

    /** trustStore 中 CA 证书的别名 */
    public static final String TRUST_ALIAS_IOT_CA = "iot-ca";
}