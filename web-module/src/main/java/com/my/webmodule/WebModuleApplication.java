package com.my.webmodule;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = {
        "com.my.webmodule",
        "com.my.businessmodule",
        "com.my.commonmodule"
})
@EnableScheduling // 启动定时任务
@MapperScan("com.my.businessmodule.mapper.**")                  // 开启mapper层扫描
@ConfigurationPropertiesScan("com.my.commonmodule.properties")  // 开启扫描配置
public class WebModuleApplication {
    public static void main(String[] args) {
        SpringApplication.run(WebModuleApplication.class, args);
    }
}
