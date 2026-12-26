package com.my.businessmodule.service.sys.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.my.businessmodule.mapper.sys.SysRoleInfoMapper;
import com.my.businessmodule.model.sys.SysRoleInfo;
import com.my.businessmodule.service.sys.SysRoleInfoService;
import org.springframework.stereotype.Service;

@Service
public class SysRoleInfoServiceImpl extends ServiceImpl<SysRoleInfoMapper, SysRoleInfo> implements SysRoleInfoService {
}