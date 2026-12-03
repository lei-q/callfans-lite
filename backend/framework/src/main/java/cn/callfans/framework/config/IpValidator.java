package cn.callfans.framework.config;

import cn.callfans.commons.annotation.Ip;
import cn.hutool.core.net.Ipv4Util;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;


@Slf4j
public class IpValidator implements ConstraintValidator<Ip, String> {

    private boolean required = false;

    @Override
    public void initialize(Ip constraintAnnotation) {
        //获取到填的值:true或者false
        this.required = constraintAnnotation.required();

    }

    @Override
    public boolean isValid(String s, ConstraintValidatorContext constraintValidatorContext) {
        if (required) {
            // 加入校验
            if (StringUtils.isEmpty(s)) {
                constraintValidatorContext.disableDefaultConstraintViolation();
                constraintValidatorContext.buildConstraintViolationWithTemplate("ip地址信息不可为空").addConstraintViolation();
                return false;
            }
            return validator(s);
        }
        return false;
    }


    public static boolean validator(String ipAddr) {
        try {
            return Ipv4Util.isInnerIP(ipAddr);
        } catch (IllegalArgumentException e) {
            log.error("ip地址格式非法：【{}】", ipAddr);
        }
        return false;
    }
}
