package com.my.businessmodule.service.device.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.my.businessmodule.mapper.device.DeviceGroupMapper;
import com.my.businessmodule.model.device.DeviceGroup;
import com.my.businessmodule.service.device.DeviceGroupService;
import org.springframework.stereotype.Service;

@Service
public class DeviceGroupServiceImpl extends ServiceImpl<DeviceGroupMapper, DeviceGroup> implements DeviceGroupService {
}