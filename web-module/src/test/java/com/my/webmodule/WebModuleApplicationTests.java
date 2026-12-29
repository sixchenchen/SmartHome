package com.my.webmodule;


import com.my.commonmodule.utils.SaltPasswordUtils;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;

import static org.assertj.core.api.Assertions.assertThat;

@Slf4j
@SpringBootTest
class WebModuleApplicationTests {

    // 注意：连接时使用 ssl:// 协议头
    String broker = "ssl://127.0.0.1:8883";
    String clientId = "java-backend";
    // 你的证书密码（前面打包 p12 时设置的密码）
    String password = "123456";

    @Test
    public void testHash() {
        String salt = "667f13ac5e1c4dbdddb7f4c288bb0856";
        String password = "65933";

        String hash = SaltPasswordUtils.hash(password, salt);
        System.out.println("计算哈希: " + hash);
        System.out.println("数据库值: fae340eae69a2dfad416154a5d47474ce546d2c2ba9bc57fa8c0b833a6886aff");
        System.out.println("是否一致: " + hash.equals("fae340eae69a2dfad416154a5d47474ce546d2c2ba9bc57fa8c0b833a6886aff"));
    }
}
