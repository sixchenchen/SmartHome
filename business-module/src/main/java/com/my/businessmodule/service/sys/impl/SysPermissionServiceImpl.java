package com.my.businessmodule.service.sys.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.my.businessmodule.mapper.sys.SysPermissionMapper;
import com.my.businessmodule.model.sys.SysPermission;
import com.my.businessmodule.service.sys.SysPermissionService;
import org.springframework.stereotype.Service;

@Service
public class SysPermissionServiceImpl extends ServiceImpl<SysPermissionMapper, SysPermission> implements SysPermissionService {
}