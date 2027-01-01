package com.my.commonmodule.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * MQTT 双通道标签：用于日志、异常提示、客户端 ID 等场景
 */
@Getter
@AllArgsConstructor
public enum MqttChannelLabel {

    RUNTIME("RUNTIME", "运行时内部通道"),
    PROVISION("PROVISION", "设备注册通道");

    private final String label;
    private final String desc;

    /** 统一的日志/异常前缀，如 "[RUNTIME]" */
    public String tag() {
        return "[" + label + "]";
    }
}