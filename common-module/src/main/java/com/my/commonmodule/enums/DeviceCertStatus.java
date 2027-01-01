package com.my.commonmodule.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum DeviceCertStatus {

    PENDING_CERT("PENDING_CERT", "待签发（等待设备上传CSR）"),
    ACTIVE("ACTIVE", "生效中"),
    REVOKED("REVOKED", "已吊销"),
    EXPIRED("EXPIRED", "已过期");

    private final String code;
    private final String desc;

    public static DeviceCertStatus fromCode(String code) {
        for (DeviceCertStatus s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        throw new IllegalArgumentException("未知的证书状态: " + code);
    }
}