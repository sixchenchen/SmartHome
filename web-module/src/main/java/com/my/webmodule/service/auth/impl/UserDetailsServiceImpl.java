package com.my.webmodule.service.auth.impl;

import com.my.businessmodule.mapper.sys.SysUserMapper;
import com.my.businessmodule.mapper.sys.SysPermissionMapper;
import com.my.businessmodule.mapper.sys.SysRoleInfoMapper;
import com.my.businessmodule.mapper.sys.SysRoleMapper;
import com.my.businessmodule.model.sys.SysUser;
import com.my.businessmodule.model.sys.SysRole;
import com.my.commonmodule.constants.UserConstants;
import com.my.commonmodule.enums.EnableStatus;
import com.my.webmodule.security.SecurityUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserDetailsServiceImpl implements UserDetailsService {

    private final SysUserMapper sysUserMapper;
    private final SysRoleInfoMapper sysRoleInfoMapper;
    private final SysRoleMapper sysRoleMapper;
    private final SysPermissionMapper sysPermissionMapper;

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        // 1. 查用户
        SysUser user = sysUserMapper.selectByUsername(username);
        if (user == null) {
            throw new UsernameNotFoundException("用户不存在: " + username);
        }

        // 2. 查角色ID列表（通过 sys_role_info）
        List<Long> roleIds = sysRoleInfoMapper.selectRoleIdsByUserId(user.getId());
        List<SimpleGrantedAuthority> authorities = new ArrayList<>();

        if (!CollectionUtils.isEmpty(roleIds)) {
            List<SysRole> roles = sysRoleMapper.selectRolesByIds(roleIds);
            if (!CollectionUtils.isEmpty(roles)) {
                roles.stream()
                        .filter(role -> EnableStatus.fromCode(role.getStatus()) == EnableStatus.ENABLED)
                        .forEach(role -> authorities.add(new SimpleGrantedAuthority(UserConstants.ROLE_PREFIX + role.getRoleCode())));
            }

            List<String> permCodes = sysPermissionMapper.selectPermCodesByRoleIds(roleIds);
            if (!CollectionUtils.isEmpty(permCodes)) {
                permCodes.forEach(code -> authorities.add(new SimpleGrantedAuthority(code)));
            }
        }
        // 5. 返回自定义的 SecurityUser
        return new SecurityUser(user, authorities);
    }
}