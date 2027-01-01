package com.my.commonmodule.exception;

/**
 * MQTT 启动期配置/初始化异常。
 * <p>
 * 仅用于 Bean 初始化阶段（TLS 证书、Broker 配置校验等），
 * 与面向 HTTP 请求的 BusinessException 区分开。
 * 抛出后会导致 Spring 容器启动失败，并保留 cause 链便于排查。
 * </p>
 */
public class MqttInitException extends RuntimeException {

    public MqttInitException(String message) {
        super(message);
    }

    public MqttInitException(String message, Throwable cause) {
        super(message, cause);
    }
}