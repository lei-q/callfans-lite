package cn.callfans.commons.utils.bean;

import cn.callfans.commons.utils.collection.CollectionUtils;
import cn.hutool.core.bean.BeanUtil;
import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import java.util.List;
import java.util.function.Consumer;

/**
 * 对象封装类
 */
public class PropertyUtils {

    /**
     * 从list A coyp 到 list
     * @param list
     * @param clazz
     * @return
     * @param <T>
     */
    public static <T> List<T> copy(List<?> list, Class<T> clazz) {
        String oldDb = JSON.toJSONString(list);
        return JSON.parseArray(oldDb, clazz);
    }

    /**
     * 从对象A copy 到 对象B
     * @param ob
     * @param clazz
     * @return
     * @param <T>
     */
    public static <T> T copy(Object ob, Class<T> clazz) {
        String oldDb = JSON.toJSONString(ob);
        return JSON.parseObject(oldDb, clazz);

    }

    public static <T> T toBean(Object source, Class<T> targetClass) {
        return BeanUtil.toBean(source, targetClass);
    }

    public static <T> T toBean(Object source, Class<T> targetClass, Consumer<T> peek) {
        T target = toBean(source, targetClass);
        if (target != null) {
            peek.accept(target);
        }
        return target;
    }

    public static <S, T> List<T> toBean(List<S> source, Class<T> targetType) {
        if (source == null) {
            return null;
        }
        return CollectionUtils.convertList(source, s -> toBean(s, targetType));
    }

    public static <S, T> List<T> toBean(List<S> source, Class<T> targetType, Consumer<T> peek) {
        List<T> list = toBean(source, targetType);
        if (list != null) {
            list.forEach(peek);
        }
        return list;
    }

    public static <S, T> Page<T> toBean(Page<S> source, Class<T> targetType) {
        return toBean(source, targetType, null);
    }

    public static <S, T> Page<T> toBean(Page<S> source, Class<T> targetType, Consumer<T> peek) {
        if (source == null) {
            return null;
        }
        List<T> list = toBean(source.getRecords(), targetType);
        if (peek != null) {
            list.forEach(peek);
        }
        Page<T> objectPage = new Page<>(source.getCurrent(), source.getSize(), source.getTotal());
        objectPage.setRecords(list);
        return objectPage;
    }

}
