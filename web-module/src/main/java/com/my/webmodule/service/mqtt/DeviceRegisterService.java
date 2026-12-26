package com.my.webmodule.service.mqtt;


import com.my.businessmodule.dto.DeviceRegisterRequest;
import com.my.businessmodule.vo.device.DeviceRegisterResponse;

public interface DeviceRegisterService {

    /**
     * 处理设备注册
     *
     * @param request 注册请求
     * @return 注册响应（含 MQTT 凭据）
     */
    DeviceRegisterResponse register(DeviceRegisterRequest request);
}