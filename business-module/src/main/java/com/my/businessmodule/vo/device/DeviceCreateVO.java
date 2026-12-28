package com.my.businessmodule.vo.device;

import lombok.Data;

/**
 * 设备创建结果
 *
 * <p>CSR 流程下后端不接触私钥，故不返回 certPem/privateKeyPem。
 * 证书在设备上传 CSR 后通过签发接口获取。</p>
 */
@Data
public class DeviceCreateVO {

    /** 设备 MAC */
    private String deviceId;

    /** 绑定码（印到设备标签） */
    private String bindCode;

    /** 证书状态：PENDING_CERT（等待设备上传 CSR） */
    private String certStatus;
}
