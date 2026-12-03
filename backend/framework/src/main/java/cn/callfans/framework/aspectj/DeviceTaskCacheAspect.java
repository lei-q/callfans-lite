package cn.callfans.framework.aspectj;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.framework.annotations.DeviceIdsFlag;
import cn.callfans.framework.annotations.DeviceTaskCacheOpera;
import cn.callfans.framework.cache.RedisUtil;
import jakarta.annotation.Resource;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.lang.reflect.Field;
import java.util.List;

/**
 * @描述：设备使用中检查
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月03日 14:22
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Aspect
@Component
public class DeviceTaskCacheAspect {

    @Resource
    private RedisUtil redisUtil;

    @Value("${callfans.profile.flag:uat}")
    private String profileFlag;

    @Around("@annotation(opera) ")
    public Object addDeviceTaskCache(ProceedingJoinPoint pjp, DeviceTaskCacheOpera opera) throws Throwable {
        Object arg = pjp.getArgs()[0];
        Class<?> aClass = arg.getClass();
        for (Field declaredField : aClass.getDeclaredFields()) {
            if (declaredField.isAnnotationPresent(DeviceIdsFlag.class)) {
                declaredField.setAccessible(true);
                List<Long> devceIds = (List<Long>) declaredField.get(arg);
                devceIds.forEach(id -> redisUtil.set(profileFlag.concat(":task:".concat(String.valueOf(id))), String.valueOf(id), 1800));
            }
        }
        return pjp.proceed();
    }

    public boolean deviceInUsedCheck(String deviceId) {
        String s = profileFlag + ":task:".concat(deviceId);
        if (redisUtil.hasKey(s)) {
            throw new BusinessException("设备正在使用中");
        }
        return true;
    }
}
