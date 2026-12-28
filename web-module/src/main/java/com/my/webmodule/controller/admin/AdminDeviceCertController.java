package com.my.webmodule.controller.admin;

import com.my.businessmodule.vo.device.DeviceCreateVO;
import com.my.commonmodule.constants.PermissionConstants;
import com.my.commonmodule.response.ApiResponse;
import com.my.webmodule.service.cert.DeviceCertService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

/**
 * 设备证书签发管理
 *
 * <p>设备端生成 EC 密钥对 + CSR，后端只解析 CSR、签发证书，不接触私钥。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/admin/devices")
@RequiredArgsConstructor
public class AdminDeviceCertController {

    private final DeviceCertService deviceCertService;

    /**
     * 上传 CSR 签发证书
     *
     * <p>权限：device:create（复用设备创建权限）。
     * 管理员鉴权 + 审计；CSR CN 必须与设备 MAC 一致。</p>
     */
    @PostMapping("/{mac}/cert/issue")
    @PreAuthorize("hasAuthority('" + PermissionConstants.DEVICE_CREATE + "')")
    public ApiResponse<CertIssueResponse> issueCert(
            @PathVariable String mac,
            @RequestBody CertIssueRequest request) {

        DeviceCertService.IssuedCertMaterial material;
        try {
            material = deviceCertService.issueFromCsr(mac.toUpperCase(), request.getCsrPem());
        } catch (IllegalArgumentException e) {
            // CSR 解析/CN 校验失败
            return ApiResponse.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("证书签发失败 - deviceId={}", mac, e);
            return ApiResponse.error(500, "证书签发失败：" + e.getMessage());
        }

        CertIssueResponse resp = new CertIssueResponse();
        resp.setDeviceId(mac.toUpperCase());
        resp.setCertPem(material.certPem());
        resp.setSerialNumber(material.serialNumber());
        resp.setValidFrom(material.validFrom());
        resp.setValidTo(material.validTo());
        resp.setStatus("CERT_ISSUED");
        return ApiResponse.success(resp);
    }

    @Data
    public static class CertIssueRequest {
        /** 设备 CSR PEM 文本 */
        private String csrPem;
    }

    @Data
    public static class CertIssueResponse {
        private String deviceId;
        private String certPem;
        private String serialNumber;
        private LocalDateTime validFrom;
        private LocalDateTime validTo;
        private String status;
    }
}
