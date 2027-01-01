package com.my.webmodule.service.cert;

/**
 * 证书配置启动期校验异常。
 * <p>
 * 用于应用启动阶段校验 CA 证书、CA 私钥、issuer-cn 配置一致性时，
 * 不一致则抛出，导致 Spring 容器启动失败，避免运行时才发现配置错误。
 * </p>
 */
public class CertConfigException extends RuntimeException {

    public CertConfigException(String message) {
        super(message);
    }

    public CertConfigException(String message, Throwable cause) {
        super(message, cause);
    }
}
