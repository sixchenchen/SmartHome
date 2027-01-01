package com.my.webmodule.mqtt.core;

import com.baomidou.mybatisplus.core.toolkit.CollectionUtils;
import com.my.commonmodule.constants.DeviceMqttConstants;
import com.my.commonmodule.constants.MqttTlsConstants;
import com.my.commonmodule.enums.MqttChannelLabel;
import com.my.commonmodule.exception.BusinessException;
import com.my.commonmodule.exception.MqttInitException;
import com.my.commonmodule.properties.MqttProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.integration.annotation.ServiceActivator;
import org.springframework.integration.channel.DirectChannel;
import org.springframework.integration.core.MessageProducer;
import org.springframework.integration.mqtt.core.DefaultMqttPahoClientFactory;
import org.springframework.integration.mqtt.core.MqttPahoClientFactory;
import org.springframework.integration.mqtt.inbound.MqttPahoMessageDrivenChannelAdapter;
import org.springframework.integration.mqtt.outbound.MqttPahoMessageHandler;
import org.springframework.integration.mqtt.support.DefaultPahoMessageConverter;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;

/**
 * MQTT 配置：运行时内部（8885）+ 注册（8884）双通道
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
@EnableConfigurationProperties(MqttProperties.class)
public class MqttConfig {

    private final MqttProperties mqttProperties;

    // ==================== 通用：连接工厂 ====================
    private MqttPahoClientFactory createClientFactory(MqttProperties.Broker broker,
                                                      MqttChannelLabel label) {
        DefaultMqttPahoClientFactory factory = new DefaultMqttPahoClientFactory();
        MqttConnectOptions options = new MqttConnectOptions();
        String serverURI = String.format(MqttTlsConstants.SSL_URI_TEMPLATE,broker.getHost(), broker.getPort());
        options.setServerURIs(new String[]{serverURI});
        if (broker.getUsername() != null && !broker.getUsername().isEmpty()) {
            options.setUserName(broker.getUsername());
        }
        if (broker.getPassword() != null && !broker.getPassword().isEmpty()) {
            options.setPassword(broker.getPassword().toCharArray());
        }
        options.setKeepAliveInterval(broker.getKeepAliveInterval());
        options.setConnectionTimeout(broker.getConnectionTimeout());
        options.setAutomaticReconnect(broker.isAutomaticReconnect());
        options.setCleanSession(broker.isCleanSession());
        options.setMaxInflight(broker.getMaxInflight());

        try {
            options.setSocketFactory(buildSslSocketFactory(
                    broker.getCaCert(),
                    broker.getClientCert(),
                    broker.getClientCertPassword()
            ));
        } catch (Exception e) {
            throw new MqttInitException(label.tag() + " 初始化 TLS SocketFactory 失败", e);
        }
        log.info("{} MQTT 客户端工厂初始化完成, Broker: {}", label.tag(), serverURI);
        factory.setConnectionOptions(options);
        return factory;
    }

    // ==================== 运行时内部 Broker ====================
    @Bean("runtimeClientFactory")
    public MqttPahoClientFactory runtimeClientFactory() {
        return createClientFactory(mqttProperties.getRuntime(), MqttChannelLabel.RUNTIME);
    }

    @Bean("runtimeInputChannel")
    public MessageChannel runtimeInputChannel() {
        return new DirectChannel();
    }

    @Bean("runtimeInbound")
    public MessageProducer runtimeInbound() {
        MqttProperties.Broker broker = mqttProperties.getRuntime();
        validateTopics(broker, MqttChannelLabel.RUNTIME);

        String[] topics = broker.getTopics().toArray(new String[0]);
        int[] qos = broker.getQos().stream().mapToInt(Integer::intValue).toArray();

        MqttPahoMessageDrivenChannelAdapter adapter =
                new MqttPahoMessageDrivenChannelAdapter(
                        broker.getClientId() + DeviceMqttConstants.RUNTIME_INBOUND_SUFFIX,
                        runtimeClientFactory(),
                        topics
                );

        adapter.setConverter(new DefaultPahoMessageConverter());
        adapter.setQos(qos);
        adapter.setOutputChannel(runtimeInputChannel());

        log.info("{} 订阅主题: {}", MqttChannelLabel.RUNTIME.tag(), broker.getTopics());
        return adapter;
    }

    @Bean("runtimeOutputChannel")
    public MessageChannel runtimeOutputChannel() {
        return new DirectChannel();
    }

    @Bean("runtimeOutbound")
    @ServiceActivator(inputChannel = "runtimeOutputChannel")
    public MessageHandler runtimeOutbound() {
        MqttProperties.Broker broker = mqttProperties.getRuntime();

        MqttPahoMessageHandler handler =
                new MqttPahoMessageHandler(
                        broker.getClientId() + DeviceMqttConstants.RUNTIME_OUTBOUND_SUFFIX,
                        runtimeClientFactory()
                );
        handler.setAsync(true);
        handler.setDefaultQos(broker.getDefaultQos());
        handler.setDefaultRetained(false);
        return handler;
    }

    // ==================== 注册 Broker ====================
    @Bean("provisionClientFactory")
    public MqttPahoClientFactory provisionClientFactory() {
        return createClientFactory(mqttProperties.getProvision(), MqttChannelLabel.PROVISION);
    }

    @Bean("provisionInputChannel")
    public MessageChannel provisionInputChannel() {
        return new DirectChannel();
    }

    @Bean("provisionInbound")
    public MessageProducer provisionInbound() {
        MqttProperties.Broker broker = mqttProperties.getProvision();
        validateTopics(broker, MqttChannelLabel.PROVISION);

        String[] topics = broker.getTopics().toArray(new String[0]);
        int[] qos = broker.getQos().stream().mapToInt(Integer::intValue).toArray();

        MqttPahoMessageDrivenChannelAdapter adapter =
                new MqttPahoMessageDrivenChannelAdapter(
                        broker.getClientId() + DeviceMqttConstants.PROVISION_INBOUND_SUFFIX,
                        provisionClientFactory(),
                        topics
                );

        adapter.setConverter(new DefaultPahoMessageConverter());
        adapter.setQos(qos);
        adapter.setOutputChannel(provisionInputChannel());

        log.info("{} 订阅主题: {}", MqttChannelLabel.PROVISION.tag(), broker.getTopics());
        return adapter;
    }

    @Bean("provisionOutputChannel")
    public MessageChannel provisionOutputChannel() {
        return new DirectChannel();
    }

    @Bean("provisionOutbound")
    @ServiceActivator(inputChannel = "provisionOutputChannel")
    public MessageHandler provisionOutbound() {
        MqttProperties.Broker broker = mqttProperties.getProvision();

        MqttPahoMessageHandler handler =
                new MqttPahoMessageHandler(
                        broker.getClientId() + DeviceMqttConstants.PROVISION_OUTBOUND_SUFFIX,
                        provisionClientFactory()
                );
        handler.setAsync(true);
        handler.setDefaultQos(broker.getDefaultQos());
        handler.setDefaultRetained(false);
        return handler;
    }

    // ==================== 私有辅助 ====================
    /**
     * 校验订阅主题与 QoS 配置
     */
    private void validateTopics(MqttProperties.Broker broker, MqttChannelLabel label) {
        if (CollectionUtils.isEmpty(broker.getTopics())) {
            throw new MqttInitException(label.tag() + " MQTT 订阅主题清单为空！请检查配置文件。系统拒绝启动。");
        }
        if (broker.getTopics().size() != broker.getQos().size()) {
            throw new MqttInitException(label.tag() + " MQTT topics 与 qos 的数量不一致！请检查配置文件。");
        }
    }

    /**
     * 加载 CA 证书和 Java 客户端 P12 证书，构建双向认证的 SSLSocketFactory
     */
    private SSLSocketFactory buildSslSocketFactory(String caCertPath,
                                                   String p12Path,
                                                   String p12Password) throws Exception {
        // 1. 客户端身份
        KeyStore keyStore = KeyStore.getInstance(MqttTlsConstants.KEYSTORE_TYPE_PKCS12);
        try (InputStream ksStream = openCertResource(p12Path)) {
            keyStore.load(ksStream, p12Password.toCharArray());
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, p12Password.toCharArray());

        // 2. 信任根证书
        CertificateFactory cf = CertificateFactory.getInstance(MqttTlsConstants.CERT_FACTORY_TYPE_X509);
        KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
        trustStore.load(null, null);
        try (InputStream caStream = openCertResource(caCertPath)) {
            Certificate ca = cf.generateCertificate(caStream);
            trustStore.setCertificateEntry(MqttTlsConstants.TRUST_ALIAS_IOT_CA, ca);
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trustStore);

        // 3. SSLContext
        SSLContext ctx = SSLContext.getInstance(MqttTlsConstants.TLS_PROTOCOL);
        ctx.init(kmf.getKeyManagers(), tmf.getTrustManagers(), new SecureRandom());
        return ctx.getSocketFactory();
    }

    /**
     * 打开证书资源：绝对路径走文件系统，否则按 classpath 加载
     * @deprecated 复用 {@link com.my.commonmodule.utils.CertResourceUtils#openStream(String)}
     */
    @Deprecated
    private InputStream openCertResource(String path) throws java.io.IOException {
        return com.my.commonmodule.utils.CertResourceUtils.openStream(path);
    }
}