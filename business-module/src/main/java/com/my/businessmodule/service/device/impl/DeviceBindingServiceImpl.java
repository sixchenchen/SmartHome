package com.my.businessmodule.service.device.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.my.businessmodule.mapper.device.DeviceBindingMapper;
import com.my.businessmodule.model.device.DeviceBinding;
import com.my.businessmodule.service.device.DeviceBindingService;
import org.springframework.stereotype.Service;

@Service
public class DeviceBindingServiceImpl extends ServiceImpl<DeviceBindingMapper, DeviceBinding> implements DeviceBindingService {
}