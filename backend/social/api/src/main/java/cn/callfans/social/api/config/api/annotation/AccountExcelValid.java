package cn.callfans.social.api.config.api.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface AccountExcelValid {

    String[] sheetName() default "";

    String message() default "导入有未填入的字段";
}
