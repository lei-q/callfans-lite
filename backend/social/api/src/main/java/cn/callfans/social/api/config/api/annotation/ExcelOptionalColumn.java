package cn.callfans.social.api.config.api.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记导入模板中的可选列。
 * <p>
 * 表头校验（{@code AccountExcelListener#isHead}）只对未标注本注解的 {@code @ExcelProperty} 字段做严格匹配；
 * 标注后该列缺失不会报「表头不一致」，用于模板末尾追加的新列，保证老模板文件仍可导入。
 * <p>
 * 注意：EasyExcel 按 index 映射列，可选列必须追加在所有必填列之后，否则列会错位。
 *
 * @创建时间：2026年12月21日
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ExcelOptionalColumn {
}
