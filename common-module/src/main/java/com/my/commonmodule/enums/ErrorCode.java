package com.my.commonmodule.enums;

import lombok.Setter;

/**
 * 统一错误码
 *
 * code 分段约定：
 *   2xx   成功
 *   1xxx  参数类
 *   2xxx  业务通用
 *   3xxx  保留
 *   4000-4009 文件
 *   4010-4019 认证
 *   4020-4029 权限
 *   4030-4039 验证码
 *   4100-4109 固件
 *   4200-4209 设备
 *   4300-4309 OTA
 *   4400-4409 角色
 *   4500-4509 用户业务
 *   4600-4609 限流
 *   5xxx  服务端
 */
public enum ErrorCode {

    // ==================== 通用 ====================
    FAIL(401, "fail"),
    NOT_RESOURCE(404,"资源不存在"),

    // ==================== 认证（401x） ====================
    AUTH_FAILED(4010, "用户名或密码错误"),
    ACCOUNT_DISABLED(4011, "账号已禁用，请联系管理员"),
    ACCOUNT_LOCKED(4013, "账号已锁定"),
    TOKEN_INVALID(4014,"未登录或 token 已过期"),
    USER_NOT_FOUND(4015, "用户不存在"),

    // ==================== 权限（4020-4029） ====================
    PERMISSION_NOT_FOUND(4020, "权限不存在"),
    PERMISSION_CODE_EXIST(4021, "权限编码已存在"),
    PERMISSION_IN_USE(4022, "权限已被角色引用，无法删除"),
    PERMISSION_TYPE_INVALID(4023, "权限类型非法"),
    PERMISSION_CODE_IMMUTABLE(4024, "权限编码不允许修改"),

    // ==================== 验证码（4030-4039） ====================
    CAPTCHA_EXPIRED(4030, "验证码已过期，请重新获取"),
    CAPTCHA_INVALID(4031, "验证码错误"),
    CAPTCHA_REQUIRED(4032, "请输入验证码"),
    CAPTCHA_TYPE_UNSUPPORTED(4033, "暂不支持该验证码类型"),
    CAPTCHA_GENERATE_FAILED(4034, "验证码生成失败"),

    // ==================== 参数（1xxx） ====================
    PARAM_ERROR(1000, "参数错误"),
    PARAM_MISSING(1001, "缺少必要参数"),
    PARAM_INVALID(1002, "参数值非法"),
    PARAM_EMPTY(1003, "参数不能为空"),
    PASSWORD_EMPTY(1010, "密码不能为空"),
    PASSWORD_TOO_SHORT(1011, "密码长度不能少于6位"),

    // ==================== 业务 ====================
    BUSINESS_ERROR(2000, "业务异常"),

    // ==================== 文件（4000-4009） ====================
    FILE_EMPTY(4000, "文件为空"),
    FILE_TOO_LARGE(4001, "文件超过大小限制"),
    FILE_FORMAT_ERROR(4002, "文件格式错误"),
    FILE_UPLOAD_FAILED(4003, "文件上传失败"),
    FILE_NOT_FOUND(4004, "文件不存在"),
    REFRESH_TOKEN_INVALID(4012, "RefreshToken 无效或已过期，请重新登录"),

    // ==================== 固件（4100-4109） ====================
    FIRMWARE_EXIST(4100, "固件版本已存在"),
    FIRMWARE_NOT_FOUND(4101, "固件不存在"),
    FIRMWARE_DISABLED(4102, "固件已禁用"),
    FIRMWARE_FILE_TOO_LARGE(4103, "固件文件超过大小限制"),
    FIRMWARE_FILE_NOT_FOUND(4104, "固件文件不存在"),
    FIRMWARE_VERSION_EMPTY(4105, "版本号不能为空"),
    FIRMWARE_FORMAT_MUST_BIN(4106, "文件格式必须是 .bin"),
    FIRMWARE_COMPUTE_FILE_HASH(4107, "计算文件哈希失败"),
    // ==================== 设备（4200-4209） ====================
    DEVICE_NOT_FOUND(4200, "设备不存在"),
    DEVICE_OFFLINE(4201, "设备当前为离线状态，请检查电源后重试"),
    DEVICE_ID_EMPTY(4202, "设备ID为空"),
    DEVICE_ID_FORMAT_ERROR(4203, "设备ID格式错误"),
    MAC_FORMAT_ERROR(4204, "MAC 格式错误"),
    DEVICE_BINDING_CODE_ERROR(4205, "设备绑定码错误，请扫描设备机身上的二维码"),
    DEVICE_ALREADY_BOUND_SELF(4206, "您已经绑定了该设备"),
    DEVICE_ALREADY_BOUND_OTHER(4207, "该设备已被其他用户绑定"),
    DEVICE_BOUND_CONFLICT(4208, "该设备已被绑定，请刷新重试"),
    DEVICE_NOT_BOUND(4209, "您尚未绑定该设备，或已被解绑"),
    DEVICE_NO_PERMISSION(4210, "您未绑定该设备，无权操作"),
    DEVICE_NETWORK_ERROR(4211, "设备心跳超时或网络异常，请稍后重试"),
    DEVICE_ALREADY_EXIST(4212,"设备已存在"),
    DEVICE_CREATE_FAIL(4212,"设备创建失败"),


    // ==================== OTA（4300-4309） ====================
    OTA_START_FAILED(4300, "OTA 触发失败"),
    OTA_IN_PROGRESS(4301, "OTA 正在进行中"),
    OTA_VERSION_INCOMPATIBLE(4302, "OTA 版本不兼容"),
    OTA_ALREADY_LATEST(4303, "当前已是最新版本，无需升级"),

    // ==================== 角色（4400-4409） ====================
    ROLE_NOT_FOUND(4400, "角色不存在"),
    ROLE_CODE_EXIST(4401, "角色编码已存在"),
    ROLE_IN_USE(4402, "角色已分配给用户，无法删除"),
    ROLE_BUILT_IN_PROTECTED(4403, "内置角色不允许该操作"),
    ROLE_DISABLED(4404, "角色已禁用"),

    // ==================== 用户业务（4500-4509） ====================
    USERNAME_EXIST(4500, "用户名已存在"),
    USER_ROLE_REQUIRED(4501, "至少需要分配一个角色"),
    USER_STATUS_INVALID(4502, "用户状态非法"),

    // ==================== 限流（4600-4609） ====================
    RATE_LIMIT_EXCEEDED(4600, "请求过于频繁，请稍后再试"),
    RISK_VERIFICATION_REQUIRED(4601, "请求过于频繁，请完成人机验证"),
    IP_TEMPORARILY_BLOCKED(4602, "当前网络访问受限，请稍后再试"),

    // ==================== 系统（5xxx） ====================
    SYSTEM_ERROR(5000, "系统异常"),
    DB_ERROR(5001, "数据库异常"),
    CONFIG_ERROR(5002, "系统配置缺失"),
    NETWORK_ERROR(5003, "网络异常");
    private final int code;
    @Setter
    private String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int getCode() { return code; }
    public String getMessage() { return message; }
}