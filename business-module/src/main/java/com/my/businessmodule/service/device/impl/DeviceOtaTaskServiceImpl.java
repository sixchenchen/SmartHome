package com.my.businessmodule.service.device.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.my.businessmodule.mapper.device.DeviceOtaTaskMapper;
import com.my.businessmodule.model.device.DeviceOtaTask;
import com.my.businessmodule.service.device.DeviceOtaTaskService;
import org.springframework.stereotype.Service;

@Service
public class DeviceOtaTaskServiceImpl extends ServiceImpl<DeviceOtaTaskMapper, DeviceOtaTask> implements DeviceOtaTaskService {
}