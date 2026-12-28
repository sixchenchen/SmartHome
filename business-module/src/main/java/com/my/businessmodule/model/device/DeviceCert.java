package com.my.businessmodule.model.device;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 设备证书表
 *
 * <p>保存设备 mTLS 证书元数据与证书 PEM；不保存设备私钥。
 * 私钥仅在创建设备时通过接口一次性返回，后续不可再查询。</p>
 */
@Data
@TableName("device_cert")
public class DeviceCert {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 设备 MAC，关联 device_info.device_id */
    @TableField("device_id")
    private String deviceId;

    /** 证书唯一序列号 */
    @TableField("serial_number")
    private String serialNumber;

    /** 签发的 X.509 证书 PEM */
    @TableField("cert_pem")
    private String certPem;

    /** 设备公钥 SHA-256 指纹 */
    @TableField("public_key_fp")
    private String publicKeyFp;

    /** 证书 Subject CN（= deviceId 大写） */
    @TableField("subject_cn")
    private String subjectCn;

    /** 签发者 CN（= iot-ca） */
    @TableField("issuer_cn")
    private String issuerCn;

    @TableField("valid_from")
    private LocalDateTime validFrom;

    @TableField("valid_to")
    private LocalDateTime validTo;

    /** PENDING_CERT / CERT_ISSUED / ACTIVE / REVOKED / EXPIRED */
    private String status;

    @TableField("revoke_reason")
    private String revokeReason;

    @TableField(value = "create_time", fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(value = "update_time", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @TableLogic(value = "0", delval = "id")
    private Long deleted;
}
