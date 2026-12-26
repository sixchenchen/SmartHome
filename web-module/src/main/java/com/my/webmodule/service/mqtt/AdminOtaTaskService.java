package com.my.webmodule.service.mqtt;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.my.businessmodule.vo.device.OtaTaskDetailVO;
import com.my.businessmodule.vo.device.OtaTaskVO;

/**
 * 管理端 OTA 任务服务
 */
public interface AdminOtaTaskService {

    Page<OtaTaskVO> pageTasks(Integer pageNum, Integer pageSize, Integer status);

    OtaTaskDetailVO getTaskDetail(Long id);

    int cancelTask(Long id, String operator);
}
