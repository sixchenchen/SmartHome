package com.my.webmodule.service.cert;

import com.my.businessmodule.mapper.device.DeviceCertMapper;
import com.my.businessmodule.model.device.DeviceCert;
import com.my.commonmodule.properties.DeviceCertProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bouncycastle.asn1.x500.RDN;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.CRLDistPoint;
import org.bouncycastle.asn1.x509.DistributionPoint;
import org.bouncycastle.asn1.x509.DistributionPointName;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.ContentVerifierProvider;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.operator.jcajce.JcaContentVerifierProviderBuilder;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequest;
import org.springframework.stereotype.Service;

import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * 设备证书签发服务
 *
 * <p>主流程：设备端生成 EC 密钥对 + CSR，后端只解析 CSR、用 CA 签发证书，
 * 不生成也不接触设备私钥。</p>
 *
 * <p>保留 {@link #issue(String)} 仅作 dev/test 降级（后端生成密钥对），生产禁止使用。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@org.springframework.context.annotation.DependsOn("caConfigValidator")
public class DeviceCertService {

    private static final String BC_PROVIDER = "BC";
    private static final String SIGN_ALG = "SHA256withECDSA";
    private static final String KEY_GEN_ALG = "EC";
    private static final String CURVE = "secp256r1";
    /** CN = 12 位大写 hex（MAC） */
    private static final Pattern MAC_PATTERN = Pattern.compile("^[0-9A-F]{12}$");

    private final DeviceCertProperties properties;
    private final DeviceCertMapper deviceCertMapper;

    static {
        if (Security.getProvider(BC_PROVIDER) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    // ==================== 主流程：设备带 CSR 来，后端只签证书 ====================

    /**
     * 解析设备 CSR 并签发证书（不接触私钥）
     *
     * @param mac    设备 MAC（12 位大写 hex）
     * @param csrPem 设备 CSR PEM 文本
     * @return 签发结果（privateKeyPem 恒为 null）
     */
    public IssuedCertMaterial issueFromCsr(String mac, String csrPem) throws Exception {
        // 0. 校验 MAC 格式
        validateMac(mac);

        // 1. 解析 CSR
        PKCS10CertificationRequest csr = parseCsr(csrPem);

        // 2. 校验 CSR 签名（防伪造）
        verifyCsrSignature(csr);

        // 3. 校验 CSR Subject CN == mac
        String csrCn = extractCn(csr.getSubject());
        if (!mac.equals(csrCn)) {
            throw new IllegalArgumentException("CSR CN 与设备 MAC 不一致：csrCn=" + csrCn + ", mac=" + mac);
        }

        // 4. 从 CSR 提取公钥
        JcaPKCS10CertificationRequest jcaCsr = new JcaPKCS10CertificationRequest(csr).setProvider(BC_PROVIDER);
        PublicKey devicePub = jcaCsr.getPublicKey();
        SubjectPublicKeyInfo pubInfo = SubjectPublicKeyInfo.getInstance(devicePub.getEncoded());

        // 5. 加载 CA，签发证书
        PrivateKey caPrivateKey = loadCaPrivateKey();
        X509Certificate caCert = loadCaCertificate();

        LocalDateTime notBefore = LocalDateTime.now();
        LocalDateTime notAfter = notBefore.plusDays(properties.getValidDays());
        BigInteger serial = BigInteger.valueOf(System.currentTimeMillis());

        // issuer 必须与 CA 证书的真实 subject 一致：直接从 CA 证书的 DER 字节构造 X500Name，
        // 保持 RDN 原始顺序（不能用 getName()，它返回 RFC 2253 规范化字符串，会反转 RDN 顺序）
        X500Name issuerDn = X500Name.getInstance(caCert.getSubjectX500Principal().getEncoded());
        X500Name subjectDn = new X500Name("CN=" + mac + ", O=MY-Smart");

        X509v3CertificateBuilder builder = new X509v3CertificateBuilder(
                issuerDn,
                serial,
                Date.from(notBefore.atZone(java.time.ZoneId.systemDefault()).toInstant()),
                Date.from(notAfter.atZone(java.time.ZoneId.systemDefault()).toInstant()),
                subjectDn,
                pubInfo
        );

        JcaX509ExtensionUtils extUtils = new JcaX509ExtensionUtils();
        builder.addExtension(Extension.basicConstraints, false, new BasicConstraints(false));
        builder.addExtension(Extension.keyUsage, false,
                new KeyUsage(KeyUsage.digitalSignature | KeyUsage.keyAgreement));
        builder.addExtension(Extension.subjectKeyIdentifier, false,
                extUtils.createSubjectKeyIdentifier(pubInfo));
        builder.addExtension(Extension.authorityKeyIdentifier, false,
                extUtils.createAuthorityKeyIdentifier(caCert.getPublicKey()));

        // 6. CDP 扩展（指向 CRL HTTPS 地址，供 EMQX 拉取吊销列表）
        if (properties.getCdpUrl() != null && !properties.getCdpUrl().isBlank()) {
            DistributionPointName dpName = new DistributionPointName(
                    new GeneralNames(new GeneralName(GeneralName.uniformResourceIdentifier, properties.getCdpUrl())));
            builder.addExtension(Extension.cRLDistributionPoints, false,
                    new CRLDistPoint(new DistributionPoint[]{new DistributionPoint(dpName, null, null)}));
        }

        ContentSigner signer = new JcaContentSignerBuilder(SIGN_ALG)
                .setProvider(BC_PROVIDER)
                .build(caPrivateKey);

        X509CertificateHolder holder = builder.build(signer);
        X509Certificate deviceCert = new JcaX509CertificateConverter()
                .setProvider(BC_PROVIDER)
                .getCertificate(holder);

        String certPem = toPem("CERTIFICATE", deviceCert.getEncoded());
        String publicKeyFp = sha256Fingerprint(devicePub.getEncoded());

        // 7. 落库（只存证书与元数据，不存私钥）
        upsertCertRecord(mac, serial, certPem, publicKeyFp, notBefore, notAfter);

        log.info("CSR 证书签发成功 - deviceId={}, serial={}, validTo={}", mac, serial.toString(16), notAfter);

        return new IssuedCertMaterial(certPem, null, serial.toString(16), notBefore, notAfter);
    }

    // ==================== dev/test 降级（后端生成密钥对，生产禁用） ====================

    /**
     * @deprecated 仅 dev/test 降级使用。生产应走 {@link #issueFromCsr}。
     */
    @Deprecated
    public IssuedCertMaterial issue(String mac) throws Exception {
        log.warn("使用 dev 降级签发（后端生成私钥）- deviceId={}, 生产禁止", mac);
        PrivateKey caPrivateKey = loadCaPrivateKey();
        X509Certificate caCert = loadCaCertificate();

        KeyPairGenerator kpg = KeyPairGenerator.getInstance(KEY_GEN_ALG, BC_PROVIDER);
        kpg.initialize(new java.security.spec.ECGenParameterSpec(CURVE));
        KeyPair deviceKeyPair = kpg.generateKeyPair();

        LocalDateTime notBefore = LocalDateTime.now();
        LocalDateTime notAfter = notBefore.plusDays(properties.getValidDays());
        BigInteger serial = BigInteger.valueOf(System.currentTimeMillis());
        PublicKey devicePub = deviceKeyPair.getPublic();
        SubjectPublicKeyInfo pubInfo = SubjectPublicKeyInfo.getInstance(devicePub.getEncoded());

        // 保持 CA subject 原始 RDN 顺序（不能用 getName()，会反转顺序）
        X500Name issuerDn = X500Name.getInstance(caCert.getSubjectX500Principal().getEncoded());
        X500Name subjectDn = new X500Name("CN=" + mac + ", O=MY-Smart");

        X509v3CertificateBuilder builder = new X509v3CertificateBuilder(
                issuerDn,
                serial,
                Date.from(notBefore.atZone(java.time.ZoneId.systemDefault()).toInstant()),
                Date.from(notAfter.atZone(java.time.ZoneId.systemDefault()).toInstant()),
                subjectDn,
                pubInfo
        );

        JcaX509ExtensionUtils extUtils = new JcaX509ExtensionUtils();
        builder.addExtension(Extension.basicConstraints, false, new BasicConstraints(false));
        builder.addExtension(Extension.keyUsage, false,
                new KeyUsage(KeyUsage.digitalSignature | KeyUsage.keyAgreement));
        builder.addExtension(Extension.subjectKeyIdentifier, false,
                extUtils.createSubjectKeyIdentifier(pubInfo));
        builder.addExtension(Extension.authorityKeyIdentifier, false,
                extUtils.createAuthorityKeyIdentifier(caCert.getPublicKey()));

        ContentSigner signer = new JcaContentSignerBuilder(SIGN_ALG)
                .setProvider(BC_PROVIDER).build(caPrivateKey);
        X509Certificate deviceCert = new JcaX509CertificateConverter()
                .setProvider(BC_PROVIDER).getCertificate(builder.build(signer));

        String certPem = toPem("CERTIFICATE", deviceCert.getEncoded());
        String privateKeyPem = toPem("EC PRIVATE KEY", deviceKeyPair.getPrivate().getEncoded());
        String publicKeyFp = sha256Fingerprint(devicePub.getEncoded());

        upsertCertRecord(mac, serial, certPem, publicKeyFp, notBefore, notAfter);
        return new IssuedCertMaterial(certPem, privateKeyPem, serial.toString(16), notBefore, notAfter);
    }

    // ==================== 私有方法 ====================

    private void validateMac(String mac) {
        if (!MAC_PATTERN.matcher(mac).matches()) {
            throw new IllegalArgumentException("MAC 格式非法（需 12 位大写 hex）：" + mac);
        }
    }

    private PKCS10CertificationRequest parseCsr(String csrPem) throws Exception {
        try (PEMParser parser = new PEMParser(new java.io.StringReader(csrPem))) {
            Object obj = parser.readObject();
            if (obj instanceof PKCS10CertificationRequest csr) {
                return csr;
            }
            throw new IllegalArgumentException("CSR 解析失败：不是 PKCS#10 请求");
        }
    }

    private void verifyCsrSignature(PKCS10CertificationRequest csr) throws Exception {
        ContentVerifierProvider verifier = new JcaContentVerifierProviderBuilder()
                .setProvider(BC_PROVIDER)
                .build(csr.getSubjectPublicKeyInfo());
        if (!csr.isSignatureValid(verifier)) {
            throw new IllegalArgumentException("CSR 签名校验失败");
        }
    }

    private String extractCn(X500Name subject) {
        RDN[] cnRdns = subject.getRDNs(org.bouncycastle.asn1.x500.style.BCStyle.CN);
        if (cnRdns.length == 0) {
            throw new IllegalArgumentException("CSR Subject 无 CN");
        }
        return cnRdns[0].getFirst().getValue().toString();
    }

    private void upsertCertRecord(String mac, BigInteger serial, String certPem,
                                  String publicKeyFp, LocalDateTime notBefore, LocalDateTime notAfter) {
        // 幂等：同一设备已有证书则更新，否则插入
        DeviceCert existing = deviceCertMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DeviceCert>()
                        .eq(DeviceCert::getDeviceId, mac));
        if (existing != null) {
            existing.setSerialNumber(serial.toString(16));
            existing.setCertPem(certPem);
            existing.setPublicKeyFp(publicKeyFp);
            existing.setSubjectCn(mac);
            existing.setIssuerCn(properties.getIssuerCn());
            existing.setValidFrom(notBefore);
            existing.setValidTo(notAfter);
            existing.setStatus("CERT_ISSUED");
            existing.setRevokeReason(null);
            deviceCertMapper.updateById(existing);
        } else {
            DeviceCert record = new DeviceCert();
            record.setDeviceId(mac);
            record.setSerialNumber(serial.toString(16));
            record.setCertPem(certPem);
            record.setPublicKeyFp(publicKeyFp);
            record.setSubjectCn(mac);
            record.setIssuerCn(properties.getIssuerCn());
            record.setValidFrom(notBefore);
            record.setValidTo(notAfter);
            record.setStatus("CERT_ISSUED");
            deviceCertMapper.insert(record);
        }
    }

    private PrivateKey loadCaPrivateKey() throws Exception {
        try (PEMParser parser = new PEMParser(new InputStreamReader(
                new FileInputStream(properties.getCaKeyPath()), StandardCharsets.UTF_8))) {
            Object obj = parser.readObject();
            JcaPEMKeyConverter converter = new JcaPEMKeyConverter().setProvider(BC_PROVIDER);
            if (obj instanceof org.bouncycastle.openssl.PEMKeyPair pemKeyPair) {
                return converter.getKeyPair(pemKeyPair).getPrivate();
            }
            if (obj instanceof KeyPair keyPair) {
                return keyPair.getPrivate();
            }
            // PKCS#8 格式（BEGIN PRIVATE KEY）兼容
            if (obj instanceof org.bouncycastle.asn1.pkcs.PrivateKeyInfo privateKeyInfo) {
                return converter.getPrivateKey(privateKeyInfo);
            }
            throw new IllegalStateException("无法解析 CA 私钥：" + properties.getCaKeyPath());
        }
    }

    private X509Certificate loadCaCertificate() throws Exception {
        try (PEMParser parser = new PEMParser(new InputStreamReader(
                new FileInputStream(properties.getCaCertPath()), StandardCharsets.UTF_8))) {
            Object obj = parser.readObject();
            JcaX509CertificateConverter converter = new JcaX509CertificateConverter().setProvider(BC_PROVIDER);
            if (obj instanceof X509CertificateHolder holder) {
                return converter.getCertificate(holder);
            }
            throw new IllegalStateException("无法解析 CA 证书：" + properties.getCaCertPath());
        }
    }

    private String toPem(String type, byte[] der) {
        String b64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8)).encodeToString(der);
        return "-----BEGIN " + type + "-----\n" + b64 + "\n-----END " + type + "-----";
    }

    private String sha256Fingerprint(byte[] data) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(md.digest(data));
    }

    /**
     * 签发结果（CSR 流程下 privateKeyPem 恒为 null）
     */
    public record IssuedCertMaterial(
            String certPem,
            String privateKeyPem,
            String serialNumber,
            LocalDateTime validFrom,
            LocalDateTime validTo
    ) {}
}
