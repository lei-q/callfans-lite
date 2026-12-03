package cn.callfans.social.api.config.server.listener.validator;

import cn.callfans.social.api.config.api.annotation.AccountExcelValid;
import cn.callfans.commons.exception.BusinessException;
import com.alibaba.fastjson.JSON;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.Objects;

/**
 * @描述： 账号Excel报表导入校验
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月07日 15:05
 * @Copyright (c) SH-GUYUAN-版权所有
 */
public class ExcelImportValid {

    private static final Logger LOGGER = LoggerFactory.getLogger(ExcelImportValid.class);

    public static void validate(Object o, String currentSheetName) {
        LOGGER.info("开始检验文件导入字段必填信息：{}", JSON.toJSONString(currentSheetName));
        Field[] fields = o.getClass().getDeclaredFields();
        for (Field field : fields) {
            field.setAccessible(Boolean.TRUE);
            Object fieldValue = null;
            try {
                fieldValue = field.get(o);
            } catch (IllegalAccessException e) {
                throw new BusinessException("数据为空");
            }
            String upperCase = currentSheetName.toUpperCase();
            if (field.isAnnotationPresent(AccountExcelValid.class)) {
                String[] strings = field.getAnnotation(AccountExcelValid.class).sheetName();
                String message = field.getAnnotation(AccountExcelValid.class).message();
                if (/*Arrays.asList(strings).contains(upperCase) &&*/ Objects.isNull(fieldValue)) {
                    LOGGER.info("非空检验不通过，field :{}", JSON.toJSONString(field));
                    throw new BusinessException(message);
                }
            }
        }
    }
}
