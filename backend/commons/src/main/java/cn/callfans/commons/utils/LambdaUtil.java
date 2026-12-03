package cn.callfans.commons.utils;

import org.apache.ibatis.reflection.property.PropertyNamer;

import java.lang.invoke.SerializedLambda;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.function.Function;
import java.util.function.Supplier;

public class LambdaUtil {

    /**
     * @param serializedLambda 函数式接口的Lambda表达式
     * @return 字段名
     */
    public static String getColumn(SerializedLambda serializedLambda) {
        return PropertyNamer.methodToProperty(serializedLambda.getImplMethodName());
    }

    /**
     * 获取到序列化SerializedLambda
     *
     * @param supplier 方法
     * @param <T>      泛型T
     * @return SerializedLambda
     */
    public static <T> SerializedLambda getSerializedLambda(Supplier<T> supplier) throws InvocationTargetException, IllegalAccessException, NoSuchMethodException {
        // 直接调用writeReplace
        Method writeReplace = supplier.getClass().getDeclaredMethod("writeReplace");
        writeReplace.setAccessible(true);
        //反射调用
        Object sl = writeReplace.invoke(supplier);
        return (SerializedLambda) sl;
    }

    /**
     * 获取到序列化SerializedLambda
     *
     * @param supplier 方法
     * @param <T>      泛型T
     * @return SerializedLambda
     */

    public static <T, R> SerializedLambda getSerializedLambda(Function<T, R> supplier) throws InvocationTargetException, IllegalAccessException, NoSuchMethodException {
        // 直接调用writeReplace
        Method writeReplace = supplier.getClass().getDeclaredMethod("writeReplace");
        writeReplace.setAccessible(true);
        //反射调用
        Object sl = writeReplace.invoke(supplier);
        return (SerializedLambda) sl;
    }

    /**
     * 根据函数式接口获取字段名称
     *
     * @param supplier 函数式接口，例：User::getId()
     * @param <T>      泛型T
     * @param <R>      泛型R
     * @return 字段名
     */
    public static <T, R> String getColumn(Supplier<T> supplier) throws InvocationTargetException, IllegalAccessException, NoSuchMethodException {
        return getColumn(getSerializedLambda(supplier));
    }

    /**
     * 根据Lambda表达式获取到执行的方法名称
     *
     * @param supplier 函数式接口
     * @param <T>      泛型T
     * @param <T>      泛型R
     * @return 方法名称
     */
    public static <T, R> String getMethodName(Supplier<T> supplier) throws InvocationTargetException, IllegalAccessException, NoSuchMethodException {
        return getSerializedLambda(supplier).getImplMethodName();
    }

    /**
     * 根据Lambda表达式获取到执行的方法名称
     *
     * @param supplier 函数式接口
     * @param <T>      泛型T
     * @return 方法名称
     */
    public static <T,R> String getMethodName(Function<T,R> supplier) throws InvocationTargetException, IllegalAccessException, NoSuchMethodException {
        return getSerializedLambda(supplier).getImplMethodName();
    }

}