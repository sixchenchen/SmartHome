package com.my.webmodule.service.mqtt;


import com.my.businessmodule.dto.SendCommandRequest;
import com.my.businessmodule.vo.device.DeviceOtaProgressVO;
import com.my.businessmodule.vo.device.DeviceOtaStartResponse;

public interface DeviceOtaService {

    /**
     * 触发 OTA
     */
    DeviceOtaStartResponse startOta(SendCommandRequest request);

    /**
     * 查询 OTA 进度
     */
    DeviceOtaProgressVO getOtaProgress(String deviceId);

    /**
     * 管理员批量下发 OTA 升级
     */
    int batchDispatchOta(Long firmwareId, String targetProduct, String operator);
}