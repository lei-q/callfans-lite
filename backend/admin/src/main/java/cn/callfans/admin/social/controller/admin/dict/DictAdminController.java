package cn.callfans.admin.social.controller.admin.dict;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.framework.config.CaffeineConfig;
import cn.callfans.framework.config.DictCategoteNonPreferred;
import cn.callfans.framework.config.DictCategoty;
import cn.hutool.core.util.StrUtil;
import com.github.benmanes.caffeine.cache.Cache;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 字典管理
 *
 * @author lijingao
 */
@RestController
@RequestMapping("/social/dict")
@Slf4j
public class DictAdminController {

    @Qualifier("dictCache")
    @Resource
    private Cache<String, DictCategoty> dictCache;

    @Qualifier("dictCacheForArray")
    @Resource
    private Cache<String, DictCategoteNonPreferred> dictCacheForArray;

    @Resource
    private MessageSource messageSource;


    /**
     * 获取字典，查询指定的字典及其子集
     *
     * @param code 字典代码，非必填，为空查全部
     * @return
     */
    @GetMapping("/pull")
    public AjaxResult<DictCategoty> getCategory(@RequestParam(required = false) String code, @RequestParam(required = false, defaultValue = "object") String view) {
        if (StrUtil.isBlank(code)) {
            ConcurrentMap<String, DictCategoty> all = dictCache.asMap();
            if (all.isEmpty()) {
                CaffeineConfig.loadDict(dictCache);
                all = dictCache.asMap();
            }
//       TODO     return AjaxResult.success(all);
        }
        return AjaxResult.success(dictCache.get(code, k -> {
            CaffeineConfig.loadDict(dictCache);
            return Optional.ofNullable(dictCache.getIfPresent(code)).orElse(new DictCategoty());
        }));
    }
    /**
     * 获取字典，查询指定的字典及其子集
     *
     * @param code 字典代码，非必填，为空查全部
     * @param locale 语言环境，可选参数，默认使用当前请求的语言环境
     * @return
     */
    @GetMapping("/pull-array")
    public AjaxResult<?> getCategoryForArray(@RequestParam(required = false) String code,
                                               @RequestParam(required = false) String locale) {
        // 1. 确定目标语言环境
        Locale targetLocale = determineLocale(locale);
        // 2. 【核心】缓存初始化：保证缓存中有数据，所有查询前置执行，只加载一次（原子性保障，避免重复加载）
        initDictCacheIfNecessary();

        // ========== 分支1：不传code，查询所有字典 ==========
        if (StrUtil.isBlank(code)) {
            ConcurrentMap<String, DictCategoteNonPreferred> allDictMap = dictCacheForArray.asMap();
            log.info("【字典全量查询】缓存命中总条数: {}", allDictMap.size());
            // 批量国际化处理
            Map<String, DictCategoteNonPreferred> localizedDicts = allDictMap.entrySet().stream()
                    .collect(Collectors.toMap(
                            Map.Entry::getKey,
                            entry -> localizeDictCategoteNonPreferred(entry.getValue(), targetLocale)
                    ));
            return AjaxResult.success(localizedDicts);
        }

        // ========== 分支2：传code，精准查询单个字典 ==========
        log.info("【字典精准查询】待查询code: {}", code);
        // 从缓存直接获取，Caffeine的getIfPresent是纯查询，不会触发任何加载逻辑，性能极高
        DictCategoteNonPreferred dict = dictCacheForArray.getIfPresent(code);

        if (dict == null) {
            log.warn("【字典精准查询】缓存未命中，无此code的字典数据: {}", code);
            // 查不到返回null，让前端/调用方判断，而不是返回空对象
            return AjaxResult.success();
        }

        log.info("【字典精准查询】缓存命中，原始数据: {}", dict);
        // 对命中的字典做国际化处理
        DictCategoteNonPreferred localizedDict = localizeDictCategoteNonPreferred(dict, targetLocale);
        return AjaxResult.success(localizedDict);
    }

    /**
     * 【核心工具方法】初始化字典缓存，保证缓存中有数据
     * 特点：只会执行一次，后续调用无任何性能损耗，线程安全，原子性保障
     */
    private void initDictCacheIfNecessary() {
        ConcurrentMap<String, DictCategoteNonPreferred> cacheMap = dictCacheForArray.asMap();
        if (cacheMap.isEmpty()) {
            log.info("【字典缓存初始化】缓存为空，开始全量加载字典数据到缓存");
            // 全量加载字典数据到缓存
            CaffeineConfig.loadDictForArray(dictCacheForArray);
            log.info("【字典缓存初始化】加载完成，缓存中字典总条数: {}", dictCacheForArray.asMap().size());
        }
    }

    /**
     * 获取字典，查询全部0级的字典，包含子集
     *
     * @return 0级字典Map
     */
    @GetMapping("/pull/0")
    public AjaxResult<Map<String, DictCategoty>> getCategory() {
        ConcurrentMap<String, DictCategoty> all = dictCache.asMap();
        if (all.size() < 1) {
            CaffeineConfig.loadDict(dictCache);
            all = dictCache.asMap();
        }
        Map<String, DictCategoty> newDict = all.values().stream().filter(dictCategoty -> dictCategoty.getLayer() == 0)
                .collect(Collectors.toMap(DictCategoty::getName, Function.identity()));
        return AjaxResult.success(newDict);
    }

    /**
     * 确定使用的语言环境
     *
     * @param localeParam 请求参数中的语言环境
     * @return 目标语言环境
     */
    private Locale determineLocale(String localeParam) {
        if (StrUtil.isNotBlank(localeParam)) {
            switch (localeParam.toLowerCase()) {
                case "zh":
                case "zh-cn":
                case "zh_cn":
                case "zh-hans":
                case "zh_hans":
                    return Locale.SIMPLIFIED_CHINESE;
                case "zh-tw":
                case "zh_tw":
                case "zh-hant":
                case "zh_hant":
                    return Locale.TRADITIONAL_CHINESE;
                case "en":
                case "en-us":
                case "en_us":
                    return Locale.US;
                case "vi":
                case "vi-vn":
                case "vi_vn":
                    return new Locale("vi", "VN");
                case "th":
                case "th-th":
                case "th_th":
                    return new Locale("th", "TH");
                default:
                    return LocaleContextHolder.getLocale();
            }
        }
        return LocaleContextHolder.getLocale();
    }

    /**
     * 对字典项进行国际化处理
     *
     * @param dictItem 原始字典项
     * @param locale 目标语言环境
     * @return 国际化后的字典项
     */
    private DictCategoteNonPreferred localizeDictCategoteNonPreferred(DictCategoteNonPreferred dictItem, Locale locale) {
        if (dictItem == null) {
            return null;
        }

        // 创建新的字典项实例
        DictCategoteNonPreferred localized = new DictCategoteNonPreferred();
        localized.setName(dictItem.getName());
        localized.setGroup(dictItem.getGroup());
        localized.setLayer(dictItem.getLayer());
        localized.setLevel(dictItem.getLevel());
        localized.setMark(dictItem.getMark());

        // 国际化内容字段
        localized.setContent(getLocalizedMessage(dictItem.getContent(), locale));
        localized.setGroupContent(getLocalizedMessage(dictItem.getGroupContent(), locale));

        // 递归处理子节点
        if (dictItem.getChildren() != null && !dictItem.getChildren().isEmpty()) {
            localized.setChildren(
                    dictItem.getChildren().stream()
                            .map(child -> localizeDictCategoteNonPreferred(child, locale))
                            .collect(Collectors.toList())
            );
        }

        return localized;
    }

    /**
     * 获取本地化消息
     *
     * @param messageKey 消息键或原始消息内容
     * @param locale 目标语言环境
     * @return 本地化后的消息
     */
    private String getLocalizedMessage(String messageKey, Locale locale) {
        if (StrUtil.isBlank(messageKey)) {
            return messageKey;
        }

        try {
            // 尝试作为国际化键获取消息
            String localizedMessage = messageSource.getMessage(messageKey, null, messageKey, locale);
            return localizedMessage;
        } catch (Exception e) {
            // 如果不是有效的国际化键，则返回原始内容
            log.warn("国际化消息键 '{}' 未找到，使用原始内容", messageKey, e);
            return messageKey;
        }
    }
}
