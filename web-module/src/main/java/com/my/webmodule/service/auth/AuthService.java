package com.my.webmodule.service.auth;

import com.my.businessmodule.dto.UserRegisterRequest;
import com.my.businessmodule.model.sys.SysUser;
import com.my.businessmodule.vo.LoginResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.userdetails.UserDetails;

public interface AuthService {

    SysUser register(UserRegisterRequest req);

    void recordLoginSuccess(String username, HttpServletRequest request);

    void recordLoginFailure(String username, HttpServletRequest request, String reason);

    LoginResponse processLoginSuccess(UserDetails userDetails, HttpServletRequest request, String deviceType);

    LoginResponse processRefreshSuccess(UserDetails userDetails, SysUser user, String deviceType);
}