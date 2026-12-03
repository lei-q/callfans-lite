package cn.callfans.social.api.config.server.impl.dispatch;

import com.baomidou.mybatisplus.core.toolkit.LambdaUtils;
import com.baomidou.mybatisplus.core.toolkit.support.ColumnCache;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

/**
 * 测试用：给仅用 Mockito 的单测临时注入 MyBatis-Plus lambda 列缓存（含父类字段），并在用例结束后还原，
 * 避免像「静态初始化 TableInfo」那样改动进程内共享状态、影响其它依赖 TableInfo / 其它缓存形态的测试。
 */
public final class LambdaCacheSandbox {

    private final Map<String, Map<String, ColumnCache>> saved = new HashMap<>();
    private final Map<String, Boolean> hadEntry = new HashMap<>();

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, ColumnCache>> cacheMap() throws ReflectiveOperationException {
        Field f = LambdaUtils.class.getDeclaredField("COLUMN_CACHE_MAP");
        f.setAccessible(true);
        return (Map<String, Map<String, ColumnCache>>) f.get(null);
    }

    public void install(Class<?>... entities) {
        try {
            Map<String, Map<String, ColumnCache>> cache = cacheMap();
            for (Class<?> entity : entities) {
                hadEntry.put(entity.getName(), cache.containsKey(entity.getName()));
                saved.put(entity.getName(), cache.get(entity.getName()));
                Map<String, ColumnCache> inner = new HashMap<>();
                for (Class<?> c = entity; c != null && c != Object.class; c = c.getSuperclass()) {
                    for (Field f : c.getDeclaredFields()) {
                        String name = f.getName();
                        inner.put(LambdaUtils.formatKey(name), new ColumnCache(name, name + " AS " + name));
                    }
                }
                cache.put(entity.getName(), inner);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    public void restore() {
        try {
            Map<String, Map<String, ColumnCache>> cache = cacheMap();
            for (Map.Entry<String, Boolean> e : hadEntry.entrySet()) {
                if (e.getValue()) cache.put(e.getKey(), saved.get(e.getKey()));
                else cache.remove(e.getKey());
            }
            hadEntry.clear();
            saved.clear();
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
