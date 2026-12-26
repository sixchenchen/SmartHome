package com.my.webmodule.service.user;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.my.businessmodule.dto.PasswordChangeRequest;
import com.my.businessmodule.dto.UserProfileUpdateRequest;
import com.my.businessmodule.vo.LoginLogVO;
import com.my.businessmodule.vo.UserProfileVO;

/**
 * 用户中心服务
 */
public interface UserProfileService {

    UserProfileVO getProfile(Long userId);

    UserProfileVO updateProfile(Long userId, UserProfileUpdateRequest request);

    void changePassword(Long userId, PasswordChangeRequest request);

    Page<LoginLogVO> pageLoginLogs(Long userId, Integer pageNum, Integer pageSize);
}
