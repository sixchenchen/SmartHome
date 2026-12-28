package com.my.commonmodule.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 设备证书签发配置
 *
 * <p>敏感路径与密码通过环境变量注入，不写默认值。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "device.cert")
public class DeviceCertProperties {

    /**
     * 签发实现类型：BC_LOCAL(dev/test) / KMS(prod 预留)
     */
    private String issuerType = "BC_LOCAL";

    /**
     * CA 证书（公钥）路径
     */
    private String caCertPath;

    /**
     * CA 私钥路径（仅 BC_LOCAL 模式使用；prod 走 KMS，不读此项）
     */
    private String caKeyPath;

    /**
     * CA 私钥密码（环境变量注入，无默认）
     */
    private String caKeyPassword;

    /**
     * 证书有效期（天），默认 397
     */
    private int validDays = 397;

    /**
     * CA 签发者 CN
     */
    private String issuerCn = "iot-ca";

    /**
     * CRL Distribution Point URL（指向 CRL 的 HTTPS 地址，供 EMQX 拉取）
     */
    private String cdpUrl;
}
