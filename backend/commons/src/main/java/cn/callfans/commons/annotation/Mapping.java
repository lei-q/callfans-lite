package cn.callfans.commons.annotation;

import org.springframework.core.annotation.AliasFor;

import java.lang.annotation.*;

/**
 * @author lay
 */
@Target({ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Mapping {
    @AliasFor("field")
    String value() default "";

    @AliasFor("value")
    String field();

    int index() default 1;

    String next() default "";
}
