package cn.callfans.framework.config;

import cn.callfans.commons.annotation.ExcelValid;
import cn.callfans.commons.annotation.Ip;
import lombok.extern.slf4j.Slf4j;

import java.lang.reflect.Field;
import java.util.Objects;

@Slf4j
public class ExcelImportValid {

    /**
     * Excel导入字段校验
     *
     * @param object 校验的JavaBean 其属性须有自定义注解
     */
    public static void valid(Object object) {
        Field[] fields = object.getClass().getDeclaredFields();
        for (Field field : fields) {
            //设置可访问
            field.setAccessible(true);
            //属性的值
            Object fieldValue = null;
            try {
                fieldValue = field.get(object);
            } catch (IllegalAccessException e) {
                throw new RuntimeException("导入参数检查失败");
            }
            //是否包含必填校验注解
            boolean isExcelValid = field.isAnnotationPresent(ExcelValid.class);
            if (isExcelValid && Objects.isNull(fieldValue)) {
                log.error(field.getAnnotation(ExcelValid.class).message());
                throw new RuntimeException(field.getAnnotation(ExcelValid.class).message());
            }

            boolean isIp = field.isAnnotationPresent(Ip.class);
            if (isIp && !IpValidator.validator(fieldValue.toString())) {
                log.error(field.getAnnotation(Ip.class).message());
                throw new RuntimeException(field.getAnnotation(Ip.class).message());
            }
        }
    }
}
