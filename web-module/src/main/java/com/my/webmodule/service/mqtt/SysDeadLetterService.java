package com.my.webmodule.service.mqtt;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import com.my.businessmodule.model.device.SysDeadLetter;

public interface SysDeadLetterService extends IService<SysDeadLetter> {
    void saveDeadLetter(String topic, String payload, Exception e, boolean isRetryable);
    Page<SysDeadLetter> pageDeadLetters(Integer pageNum, Integer pageSize);

    SysDeadLetter getDetail(Long id);

    void replay(Long id);

    void ignore(Long id);
}