package cn.callfans.commons.reflect;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import lombok.Data;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.dynamic.DynamicType;
import net.bytebuddy.implementation.FixedValue;

import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ObjectUtil {


    public static <T> T addField(T bean, String fieldName, Type fieldType) {
        // 根据字段类型设置默认值
        Object defaultValue = getDefaultValueForType(fieldType);

        // 动态添加字段
        DynamicType.Unloaded<T> dynamicBean = (DynamicType.Unloaded<T>) new ByteBuddy()
                .subclass(bean.getClass())
                .defineField(fieldName, fieldType)
                .defineMethod(StrUtil.upperFirstAndAddPre(fieldName, "get"), fieldType, Modifier.PUBLIC)
                .intercept(FixedValue.value(defaultValue))
                .make();
        // 加载修改后的类
        Class<? extends T> loadedClass = dynamicBean.load(ObjectUtil.class.getClassLoader())
                .getLoaded();

        // 测试动态字段
        return BeanUtil.copyProperties(bean, loadedClass);

    }

    // 根据类型返回默认值
    private static Object getDefaultValueForType(Type type) {
        if (type == Integer.class || type == int.class) {
            return 0;
        } else if (type == String.class) {
            return "";
        } else if (type == Boolean.class || type == boolean.class) {
            return false;
        } else if (type == Long.class || type == long.class) {
            return 0L;
        } else if (type == Double.class || type == double.class) {
            return 0.00;
        } else if (type == Float.class || type == float.class) {
            return 0.0f;
        } else if (type == Map.class) {
            return new HashMap<>();
        } else if (type == List.class) {
            return new ArrayList<>();
        } else {
            return new Object();
        }
    }

    @Data
    public static class MyBean {
        private String name;
        // 初始无 deptId 字段
    }

    public static void main(String[] args) {
        MyBean myBean = new MyBean();
        myBean.setName("sadd");
        MyBean myBean1 = addField(myBean, "deptId", Map.class);
//        ReflectUtil.setFieldValue(myBean1, "deptId", 233223);
        Object fieldValue = ReflectUtil.getFieldValue(myBean1, "deptId");
        System.out.println("myBean1 = " + JSONUtil.toJsonStr(myBean1));


        System.out.println("fieldValue = " + fieldValue);


    }

}