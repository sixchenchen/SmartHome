package com.my.webmodule.service.cert;

import com.my.commonmodule.properties.DeviceCertProperties;
import com.my.commonmodule.utils.CertResourceUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bouncycastle.asn1.x500.RDN;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Date;
import java.util.HexFormat;

/**
 * CA 证书配置启动期校验器。
 * <p>
 * 在 Spring 容器启动时执行，校验 CA 证书、CA 私钥、issuer-cn 配置三者一致，
 * 任一失败则抛 {@link CertConfigException} 使应用启动失败。
 * </p>
 *
 * <p>校验项：
 * <ul>
 *   <li>CA 证书文件存在且可解析</li>
 *   <li>CA 私钥文件存在且可解析（支持 PKCS#1 SEC1 / PKCS#8）</li>
 *   <li>CA 私钥与证书公钥匹配（公钥 DER 字节比对）</li>
 *   <li>CA 证书 Subject CN == properties.issuerCn</li>
 *   <li>CA 证书未过期</li>
 *   <li>CA 证书 BasicConstraints = CA:true</li>
 *   <li>validDays > 0</li>
 * </ul>
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CaConfigValidator implements InitializingBean {

    private static final String BC_PROVIDER = "BC";
    private static final String SIGN_ALG = "SHA256withECDSA";
    private static final String SHA_256 = "SHA-256";

    private final DeviceCertProperties properties;

    static {
        if (Security.getProvider(BC_PROVIDER) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    @Override
    public void afterPropertiesSet() {
        // a. 加载 CA 证书
        X509Certificate caCert = loadCaCertificate();

        // b. 加载 CA 私钥
        PrivateKey caPrivateKey = loadCaPrivateKey();

        // c. 私钥与证书公钥匹配
        verifyKeyPairMatch(caCert, caPrivateKey);

        // d. CN 一致性
        verifyCnMatch(caCert);

        // e. 证书未过期
        verifyNotExpired(caCert);

        // f. BasicConstraints = CA:true
        verifyBasicConstraintsCa(caCert);

        // g. validDays > 0
        verifyValidDays();

        // 打 INFO 日志
        logSuccess(caCert);
    }

    // ==================== 校验项 ====================

    private X509Certificate loadCaCertificate() {
        String path = properties.getCaCertPath();
        try (PEMParser parser = new PEMParser(new InputStreamReader(
                CertResourceUtils.openStream(path), StandardCharsets.UTF_8))) {
            Object obj = parser.readObject();
            if (obj instanceof X509CertificateHolder holder) {
                return new JcaX509CertificateConverter()
                        .setProvider(BC_PROVIDER)
                        .getCertificate(holder);
            }
            throw new CertConfigException("CA 证书解析失败：不是 X.509 证书，path=" + path);
        } catch (CertConfigException e) {
            throw e;
        } catch (Exception e) {
            throw new CertConfigException("CA 证书加载失败：path=" + path, e);
        }
    }

    private PrivateKey loadCaPrivateKey() {
        String path = properties.getCaKeyPath();
        try (PEMParser parser = new PEMParser(new InputStreamReader(
                CertResourceUtils.openStream(path), StandardCharsets.UTF_8))) {
            Object obj = parser.readObject();
            JcaPEMKeyConverter converter = new JcaPEMKeyConverter().setProvider(BC_PROVIDER);
            if (obj instanceof org.bouncycastle.openssl.PEMKeyPair pemKeyPair) {
                return converter.getKeyPair(pemKeyPair).getPrivate();
            }
            if (obj instanceof KeyPair keyPair) {
                return keyPair.getPrivate();
            }
            if (obj instanceof org.bouncycastle.asn1.pkcs.PrivateKeyInfo privateKeyInfo) {
                return converter.getPrivateKey(privateKeyInfo);
            }
            throw new CertConfigException("CA 私钥解析失败：不识别的格式，path=" + path);
        } catch (CertConfigException e) {
            throw e;
        } catch (Exception e) {
            throw new CertConfigException("CA 私钥加载失败：path=" + path, e);
        }
    }

    /**
     * 比对 CA 证书公钥与私钥对应的公钥 DER 字节，完全一致才匹配。
     */
    private void verifyKeyPairMatch(X509Certificate caCert, PrivateKey caPrivateKey) {
        PublicKey certPub = caCert.getPublicKey();
        // 从私钥推导公钥（用 KeyConverter）
        JcaPEMKeyConverter converter = new JcaPEMKeyConverter().setProvider(BC_PROVIDER);
        PublicKey derivedPub;
        try {
            // 用签名验签方式更可靠：私钥签名一段随机数据，证书公钥验签
            byte[] testData = "ca-config-validator-test".getBytes(StandardCharsets.UTF_8);
            ContentSigner signer = new JcaContentSignerBuilder(SIGN_ALG)
                    .setProvider(BC_PROVIDER)
                    .build(caPrivateKey);
            signer.getOutputStream().write(testData);
            byte[] signature = signer.getSignature();

            // 用证书公钥验签
            java.security.Signature verifier = java.security.Signature.getInstance(SIGN_ALG, BC_PROVIDER);
            verifier.initVerify(certPub);
            verifier.update(testData);
            if (!verifier.verify(signature)) {
                throw new CertConfigException(
                        "CA 私钥与证书公钥不匹配（签名验签失败）：caCertPath=" + properties.getCaCertPath()
                                + ", caKeyPath=" + properties.getCaKeyPath());
            }
        } catch (CertConfigException e) {
            throw e;
        } catch (Exception e) {
            throw new CertConfigException("CA 密钥对匹配校验失败", e);
        }
    }

    private void verifyCnMatch(X509Certificate caCert) {
        X500Name subject = X500Name.getInstance(caCert.getSubjectX500Principal().getEncoded());
        RDN[] cnRdns = subject.getRDNs(BCStyle.CN);
        if (cnRdns.length == 0) {
            throw new CertConfigException("CA 证书 Subject 无 CN：subject="
                    + caCert.getSubjectX500Principal().getName());
        }
        String certCn = cnRdns[0].getFirst().getValue().toString();
        String configCn = properties.getIssuerCn();
        if (!certCn.equals(configCn)) {
            throw new CertConfigException(
                    "CA 证书 CN 与配置不一致：配置 issuerCn=" + configCn
                            + "，证书实际 CN=" + certCn
                            + "，证书 Subject(RFC2253)=" + caCert.getSubjectX500Principal().getName());
        }
    }

    private void verifyNotExpired(X509Certificate caCert) {
        Date now = new Date();
        if (now.before(caCert.getNotBefore())) {
            throw new CertConfigException("CA 证书尚未生效：notBefore=" + caCert.getNotBefore()
                    + "，now=" + now);
        }
        if (now.after(caCert.getNotAfter())) {
            throw new CertConfigException("CA 证书已过期：notAfter=" + caCert.getNotAfter()
                    + "，now=" + now);
        }
    }

    private void verifyBasicConstraintsCa(X509Certificate caCert) {
        try {
            byte[] bcExt = caCert.getExtensionValue(Extension.basicConstraints.getId());
            if (bcExt == null) {
                throw new CertConfigException("CA 证书缺少 BasicConstraints 扩展");
            }
            org.bouncycastle.asn1.x509.BasicConstraints bc =
                    org.bouncycastle.asn1.x509.BasicConstraints.getInstance(
                            org.bouncycastle.asn1.ASN1OctetString.getInstance(bcExt).getOctets());
            if (!bc.isCA()) {
                throw new CertConfigException("CA 证书 BasicConstraints 不是 CA:true："
                        + "isCA=" + bc.isCA() + "，subject=" + caCert.getSubjectX500Principal().getName());
            }
        } catch (CertConfigException e) {
            throw e;
        } catch (Exception e) {
            throw new CertConfigException("CA 证书 BasicConstraints 校验失败", e);
        }
    }

    private void verifyValidDays() {
        if (properties.getValidDays() <= 0) {
            throw new CertConfigException("validDays 必须 > 0，当前值=" + properties.getValidDays());
        }
    }

    // ==================== 成功日志 ====================

    private void logSuccess(X509Certificate caCert) {
        String fingerprint = sha256Fingerprint(caCert);
        log.info("CA 配置校验通过 - issuerCn={}, subject(RFC2253)={}, serial={}, notBefore={}, notAfter={}, sha256Fingerprint={}",
                properties.getIssuerCn(),
                caCert.getSubjectX500Principal().getName(),
                caCert.getSerialNumber().toString(16),
                caCert.getNotBefore(),
                caCert.getNotAfter(),
                fingerprint);
    }

    private String sha256Fingerprint(X509Certificate cert) {
        try {
            MessageDigest md = MessageDigest.getInstance(SHA_256);
            byte[] der = cert.getEncoded();
            byte[] hash = md.digest(der);
            return HexFormat.of().withUpperCase().formatHex(hash);
        } catch (Exception e) {
            return "unknown";
        }
    }
}
