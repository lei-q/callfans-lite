package cn.callfans.framework.config;

import cn.callfans.commons.config.BaseEnum;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * @author lay
 */
@Configuration
@Component // 被Spring注入，支持手动调用刷新方法
@EnableScheduling // 核心注解：开启Spring定时任务，必须加！！！
public class CaffeineConfig {

    // ============ 把两个缓存对象声明为全局变量，供刷新方法调用 ============
    private Cache<String, DictCategoty> dictCache;
    private Cache<String, DictCategoteNonPreferred> dictCacheForArray;

    @Bean("dictCache")
    @Primary
    public Cache<String, DictCategoty> dictCache() {
        Cache<String, DictCategoty> cache = Caffeine.newBuilder()
                .expireAfterWrite(30, TimeUnit.MINUTES)
                .maximumSize(500)
                .build();
        loadDict(cache);
        this.dictCache = cache; // 赋值给全局变量
        return cache;
    }

    @Bean("dictCacheForArray")
    public Cache<String, DictCategoteNonPreferred> dictCacheForArray() {
        Cache<String, DictCategoteNonPreferred> cache = Caffeine.newBuilder()
                .expireAfterWrite(30, TimeUnit.MINUTES) // 保留原过期策略不变
                .maximumSize(500) // 保留原容量限制不变
                .build();
        loadDictForArray(cache);
        this.dictCacheForArray = cache; // 赋值给全局变量
        return cache;
    }

    public static void loadDict(Cache<String, DictCategoty> cache){
        List<Class<? extends BaseEnum>> classes = SubclassScanner.scanSubclasses(BaseEnum.class);
        classes.forEach(aClass -> {
            try {
                Method values = aClass.getMethod("values");
                BaseEnum[] options = (BaseEnum[]) values.invoke(aClass);
                DictCategoty dictGroup = new DictCategoty();
                dictGroup.setLayer(0);
                String group = "";
                String groupContent = "";
                if (options.length > 0) {
                    group = options[0].group();
                    groupContent = options[0].getGroupContent();
                }
                Arrays.stream(options).forEach(option -> {
                    DictCategoty dictCategoty = new DictCategoty();
                    dictCategoty.setLayer(1);
                    dictCategoty.setName(option.getName());
                    dictCategoty.setContent(option.getContent());
                    dictCategoty.setGroup(option.group());
                    dictCategoty.setGroupContent(option.getGroupContent());
                    dictCategoty.setMark(option.getMark());
                    dictCategoty.setLevel(option.getLevel());
                    cache.put(option.getName(), dictCategoty);
                    dictGroup.getChildren().put(option.getName(), dictCategoty);
                });
                dictGroup.setName(group);
                dictGroup.setContent(groupContent);
                if (!group.isEmpty()) {
                    cache.put(group, dictGroup);
                }
            } catch (NoSuchMethodException | InvocationTargetException | IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        });
    }

    public static void loadDictForArray(Cache<String, DictCategoteNonPreferred> cache){
        List<Class<? extends BaseEnum>> classes = SubclassScanner.scanSubclasses(BaseEnum.class);
        classes.forEach(aClass -> {
            try {
                Method values = aClass.getMethod("values");
                BaseEnum[] options = (BaseEnum[]) values.invoke(aClass);
                DictCategoteNonPreferred dictGroup = new DictCategoteNonPreferred();
                dictGroup.setLayer(0);
                String group = "";
                String groupContent = "";
                if (options.length > 0) {
                    group = options[0].group();
                    groupContent = options[0].getGroupContent();
                }
                Arrays.stream(options).forEach(option -> {
                    DictCategoteNonPreferred dictCategoty = new DictCategoteNonPreferred();
                    dictCategoty.setLayer(1);
                    dictCategoty.setName(option.getName());
                    dictCategoty.setContent(option.getContent());
                    dictCategoty.setGroup(option.group());
                    dictCategoty.setGroupContent(option.getGroupContent());
                    dictCategoty.setLevel(option.getLevel());
                    dictCategoty.setMark(option.getMark());
                    cache.put(option.getName(), dictCategoty);
                    dictGroup.getChildren().add(dictCategoty);
                });
                dictGroup.setName(group);
                dictGroup.setContent(groupContent);
                if (!group.isEmpty()) {
                    cache.put(group, dictGroup);
                }
            } catch (NoSuchMethodException | InvocationTargetException | IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        });
    }

    // ============ 核心新增：手动刷新缓存的方法【重点】 ============
    /**
     * 手动刷新 数组型字典缓存 dictCacheForArray
     * 执行逻辑：清空原有缓存数据 -> 重新加载最新的枚举字典数据
     * 调用时机：缓存失效查不到时、枚举值有修改后、需要更新缓存时，直接调用此方法即可
     */
    public void refreshDictCacheForArray() {
        if (this.dictCacheForArray != null) {
            this.dictCacheForArray.invalidateAll();
            loadDictForArray(this.dictCacheForArray);
        }
    }

    /**
     * 手动刷新 Map型字典缓存 dictCache (顺带提供，备用)
     */
    public void refreshDictCache() {
        if (this.dictCache != null) {
            this.dictCache.invalidateAll();
            loadDict(this.dictCache);
        }
    }

    /**
     * 一键刷新所有字典缓存（推荐用这个，一次刷新两个）
     */
    public void refreshAllDictCache() {
        refreshDictCache();
        refreshDictCacheForArray();
    }

    @Bean("comfyEvent")
    public Cache<String, Object> comfyEvent() {
        Cache<String, Object> cache = Caffeine.newBuilder()
                // 设置写入后30分钟过期
                .expireAfterWrite(3, TimeUnit.MINUTES)
                // 设置最大缓存数为100
                .maximumSize(100)
                .build();

        return cache;
    }

    /**
     * 定时刷新 dictCacheForArray 缓存 (你重点需要的)
     * 执行频率：每25分钟执行一次 (30分钟过期，提前5分钟刷新，完美规避缓存失效)
     * 执行逻辑：和手动刷新完全一致，清空旧缓存 + 重新加载最新枚举数据
     * 注解说明：fixedRate = 毫秒数，25*60*1000 = 25分钟
     */
    @Scheduled(fixedRate = 25 * 60 * 1000)
    public void autoRefreshDictCacheForArray() {
        refreshDictCacheForArray();
    }

    /**
     * 可选：顺带加上 dictCache 的自动刷新，一样25分钟一次，统一维护
     */
    @Scheduled(fixedRate = 25 * 60 * 1000)
    public void autoRefreshDictCache() {
        refreshDictCache();
    }

}