package cn.callfans.mobile.server.config.aspect;

import cn.callfans.commons.constants.GlobalErrorCodeConstants;
import cn.callfans.commons.core.domain.model.ParamErrorDetail;
import cn.callfans.commons.exception.BusinessException;
import com.google.common.collect.Lists;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Aspect
@Order(1)
@Component
public class BindingResultAspect {

    @Around("execution(* cn.callfans.admin.mobile.controller.*.*Controller.*(..))  &&  args(..,bindingResult)")
    public Object validateParam(ProceedingJoinPoint pjp, BindingResult bindingResult) throws Throwable {

        log.info("进入AOP-BindingResultAspect进行参数有效性校验....");
        if(bindingResult != null && bindingResult.hasErrors()){
            List<ParamErrorDetail> paramErrorDetails = Lists.newArrayList();
            List<String> errorMsg = new ArrayList<>();
            List<FieldError> fieldErrors = bindingResult.getFieldErrors();
            for (FieldError fieldError : fieldErrors) {
                String defaultMessage = fieldError.getDefaultMessage();
                paramErrorDetails.add(new ParamErrorDetail(fieldError.getField(), defaultMessage));
                errorMsg.add(defaultMessage);
                log.error("AOP-BindingResultAspect进行参数校验出错, 出错信息如下：参数{},{}", fieldError.getField(),defaultMessage);
            }
            throw new BusinessException(GlobalErrorCodeConstants.BAD_REQUEST.getMsg(), paramErrorDetails);
        }
        return pjp.proceed();
    }
}
