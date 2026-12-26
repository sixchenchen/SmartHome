package com.my.businessmodule.mapper.device;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.my.businessmodule.model.device.DeviceMqttAuth;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface DeviceMqttAuthMapper extends BaseMapper<DeviceMqttAuth> {
}