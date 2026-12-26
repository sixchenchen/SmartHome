package com.my.webmodule.service.captcha.impl;

import com.my.businessmodule.dto.CaptchaRequest;
import com.my.businessmodule.vo.CaptchaVO;
import com.my.commonmodule.constants.CaptchaConstants;
import com.my.commonmodule.enums.CaptchaType;
import com.my.commonmodule.properties.CaptchaProperties;
import com.my.commonmodule.utils.CaptchaImageUtils;
import com.my.webmodule.service.captcha.CaptchaHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Base64;

/**
 * 图片验证码处理器
 */
@Component
@RequiredArgsConstructor
public class ImageCaptchaHandler implements CaptchaHandler {

    private final CaptchaProperties captchaProperties;

    @Override
    public CaptchaType getType() {
        return CaptchaType.IMAGE;
    }

    @Override
    public CaptchaVO generate(CaptchaRequest request, String code) {
        byte[] image = CaptchaImageUtils.render(code, captchaProperties.getWidth(),
                captchaProperties.getHeight(), captchaProperties.getNoiseLines());

        CaptchaVO vo = new CaptchaVO();
        vo.setCaptchaType(CaptchaType.IMAGE.getCode());
        vo.setImageBase64(CaptchaConstants.IMAGE_BASE64_PREFIX + Base64.getEncoder().encodeToString(image));
        return vo;
    }
}
