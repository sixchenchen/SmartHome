package com.my.businessmodule.service.device.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.my.businessmodule.mapper.device.DeviceAlertRecordMapper;
import com.my.businessmodule.model.device.DeviceAlertRecord;
import com.my.businessmodule.service.device.DeviceAlertRecordService;
import org.springframework.stereotype.Service;

@Service
public class DeviceAlertRecordServiceImpl extends ServiceImpl<DeviceAlertRecordMapper, DeviceAlertRecord> implements DeviceAlertRecordService {
}