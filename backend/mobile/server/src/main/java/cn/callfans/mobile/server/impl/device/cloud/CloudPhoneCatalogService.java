package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudImageVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudPhoneBrandVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudPhoneModelVO;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudImageQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudImageRef;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudImageQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneModelQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneModelScrollRequest;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 云机基础数据服务：镜像、品牌机型。
 * <p>
 * 一键新机弹窗需要「镜像 / 品牌 / 机型」三级下拉框，数据都来自云 IaaS 开放平台：
 * <ul>
 *     <li>镜像：{@code POST /open-api/image/query}，已启用的镜像（平台镜像 + 本租户专属 / 自定义镜像）；</li>
 *     <li>品牌机型：{@code POST /open-api/phone-model/query}，全平台已启用的品牌机型。</li>
 * </ul>
 * 品牌机型一次有几百条，前端每开一次弹窗就打一次平台没有必要，
 * 这里按 {@code callfans.cloud.catalog.cache-ms} 做一份进程内短缓存。
 *
 * @author everyBody
 * @since 2026-11-04
 */
@Slf4j
@Service
public class CloudPhoneCatalogService {

    /**
     * 基础数据缓存时长（毫秒）
     */
    @Value("${callfans.cloud.catalog.cache-ms:300000}")
    private long cacheMs;

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    @Resource
    private CloudPlatformErrorTranslator errorTranslator;

    /**
     * 镜像缓存
     */
    private volatile List<CloudImageVO> imageCache;

    /**
     * 镜像缓存时间
     */
    private volatile long imageCacheAt;

    /**
     * 品牌机型缓存（平铺列表）
     */
    private volatile List<CloudPhoneModelVO> modelCache;

    /**
     * 品牌机型缓存时间
     */
    private volatile long modelCacheAt;

    /**
     * 查询云平台已启用的镜像。
     *
     * @return 镜像列表
     */
    public List<CloudImageVO> listImages() {
        List<CloudImageVO> cached = imageCache;
        if (cached != null && !expired(imageCacheAt)) {
            return cached;
        }
        synchronized (this) {
            if (imageCache != null && !expired(imageCacheAt)) {
                return imageCache;
            }
            List<CloudImageVO> images = new ArrayList<>();
            try {
                List<CloudImageQueryItem> items = cloudApiService.scrollAll(
                        scroller -> cloudClient.queryImages(
                                CloudImageQueryRequest.builder().scroller(scroller).build()));
                for (CloudImageQueryItem item : items) {
                    images.add(toImageVo(item));
                }
            } catch (BusinessException e) {
                throw errorTranslator.translate(e);
            }
            imageCache = images;
            imageCacheAt = System.currentTimeMillis();
            log.info("云平台镜像列表刷新完成，共[{}]个镜像", images.size());
            return images;
        }
    }

    /**
     * 查询云平台已启用的品牌机型，按品牌聚合。
     *
     * @param brand 品牌字典值，为空表示查全部品牌
     * @return 品牌机型列表（品牌 + 该品牌下的机型）
     */
    public List<CloudPhoneBrandVO> listBrands(String brand) {
        List<CloudPhoneModelVO> models = listModels();
        Map<String, CloudPhoneBrandVO> grouped = new LinkedHashMap<>();
        for (CloudPhoneModelVO model : models) {
            if (StrUtil.isNotBlank(brand) && !brand.equals(model.getBrand())) {
                continue;
            }
            CloudPhoneBrandVO group = grouped.computeIfAbsent(model.getBrand(), key -> {
                CloudPhoneBrandVO created = new CloudPhoneBrandVO();
                created.setBrand(model.getBrand());
                created.setBrandLabel(model.getBrandLabel());
                created.setModels(new ArrayList<>());
                return created;
            });
            group.getModels().add(model);
        }
        List<CloudPhoneBrandVO> brands = new ArrayList<>(grouped.values());
        brands.sort(Comparator.comparing(CloudPhoneBrandVO::getBrandLabel,
                Comparator.nullsLast(Comparator.naturalOrder())));
        return brands;
    }

    /**
     * 查询云平台已启用的品牌机型（平铺）。
     *
     * @return 品牌机型列表
     */
    public List<CloudPhoneModelVO> listModels() {
        List<CloudPhoneModelVO> cached = modelCache;
        if (cached != null && !expired(modelCacheAt)) {
            return cached;
        }
        synchronized (this) {
            if (modelCache != null && !expired(modelCacheAt)) {
                return modelCache;
            }
            List<CloudPhoneModelVO> models = new ArrayList<>();
            try {
                List<CloudPhoneModelQueryItem> items = cloudApiService.scrollAll(
                        scroller -> cloudClient.queryPhoneModels(
                                CloudPhoneModelScrollRequest.builder().scroller(scroller).build()));
                for (CloudPhoneModelQueryItem item : items) {
                    models.add(toModelVo(item));
                }
            } catch (BusinessException e) {
                throw errorTranslator.translate(e);
            }
            modelCache = models;
            modelCacheAt = System.currentTimeMillis();
            log.info("云平台品牌机型列表刷新完成，共[{}]个机型", models.size());
            return models;
        }
    }

    /**
     * 把「品牌 + 机型」解析成云平台认的品牌机型编号。
     * <p>
     * 云平台的新机接口只认品牌机型编号（如 {@code M6AAQQVQF00}），而编号没法从机型名反推：
     * 实测同一品牌下有 72 组机型重名（{@code Google Pixel 9a} 就对应两个编号），
     * 所以机型以编号为准（前端下拉框选中的就是编号）。
     * <p>
     * 为了兼容只传了机型名的调用方，这里再按「品牌 + 机型名」反查一次；
     * 命中唯一就用，命中多个（重名）报错让调用方改传编号。
     *
     * @param brand   品牌，展示名（{@code Google}）或平台字典值（{@code 10}）均可
     * @param category 机型，优先传品牌机型编号，也可以传机型名
     * @return 品牌机型编号；{@code category} 为空时返回 null（保持当前机型）
     */
    public String resolveModelCode(String brand, String category) {
        if (StrUtil.isBlank(category)) {
            return null;
        }
        String value = category.trim();
        List<CloudPhoneModelVO> models = listModels();
        // 品牌机型编号精确匹配
        for (CloudPhoneModelVO model : models) {
            if (value.equals(model.getCode())) {
                return model.getCode();
            }
        }
        // 退而按「品牌 + 机型名」反查
        String brandValue = StrUtil.trimToNull(brand);
        List<CloudPhoneModelVO> matched = models.stream()
                .filter(model -> matchBrand(model, brandValue))
                .filter(model -> value.equals(model.getName())
                        || value.equals(model.getModel())
                        || value.equals(model.getDisplayName()))
                .toList();
        if (matched.isEmpty()) {
            // 缓存可能还没到（平台刚建的机型），按编号直接问平台一次确认
            CloudPhoneModelVO exact = queryModelByCode(value);
            if (exact != null) {
                return exact.getCode();
            }
            throw new BusinessException("云机机型不存在：" + value);
        }
        if (matched.size() > 1) {
            throw new BusinessException("云机机型「" + value + "」存在多个品牌机型编号（"
                    + matched.get(0).getCode() + " 等），请改传品牌机型编号");
        }
        return matched.get(0).getCode();
    }

    /**
     * 按品牌机型编号直接查平台。
     * <p>
     * 平台的编号过滤是包含匹配，这里再按编号精确比对一次。
     *
     * @param code 品牌机型编号
     * @return 品牌机型，查不到返回 null
     */
    private CloudPhoneModelVO queryModelByCode(String code) {
        try {
            List<CloudPhoneModelQueryItem> items = cloudApiService.scrollAll(
                    scroller -> cloudClient.queryPhoneModels(
                            CloudPhoneModelScrollRequest.builder()
                                    .scroller(scroller).phoneModelCode(code).build()));
            return items.stream()
                    .filter(item -> code.equals(item.getCode()))
                    .findFirst()
                    .map(this::toModelVo)
                    .orElse(null);
        } catch (BusinessException e) {
            log.warn("按品牌机型编号[{}]查询云平台失败：{}", code, e.getMessage());
            return null;
        }
    }

    /**
     * 品牌是否匹配，兼容平台字典值与展示名。
     *
     * @param model       品牌机型
     * @param brandValue  品牌，为空表示不限品牌
     * @return 匹配返回 true
     */
    private boolean matchBrand(CloudPhoneModelVO model, String brandValue) {
        if (StrUtil.isBlank(brandValue)) {
            return true;
        }
        return brandValue.equals(model.getBrand()) || brandValue.equals(model.getBrandLabel());
    }

    /**
     * 把镜像引用解析成平台的镜像对象。
     * <p>
     * 云平台用「名称 + 标签」引用镜像（8 个镜像的名字都叫 {@code gms}，只有标签不同，
     * 只传标签不行），这里接受「名称:标签」复合串，也兼容只传标签时按标签反查名称。
     *
     * @param image 镜像引用，如 {@code gms:gms.A14.20261028.4}
     * @return 平台镜像引用；{@code image} 为空时返回 null（保持当前镜像）
     */
    public CloudImageRef resolveImage(String image) {
        if (StrUtil.isBlank(image)) {
            return null;
        }
        String value = image.trim();
        int index = value.indexOf(':');
        if (index > 0) {
            return CloudImageRef.builder()
                    .name(value.substring(0, index))
                    .tag(value.substring(index + 1))
                    .build();
        }
        // 只给了标签，按标签反查镜像名称
        for (CloudImageVO vo : listImages()) {
            if (value.equals(vo.getTag())) {
                return CloudImageRef.builder().name(vo.getName()).tag(vo.getTag()).build();
            }
        }
        throw new BusinessException("云机镜像不存在：" + value);
    }

    /**
     * 平台镜像转视图模型。
     *
     * @param item 平台镜像
     * @return 镜像视图模型
     */
    private CloudImageVO toImageVo(CloudImageQueryItem item) {
        CloudImageVO vo = new CloudImageVO();
        vo.setName(item.getName());
        vo.setTag(item.getTag());
        vo.setDisplayName(StrUtil.isBlank(item.getTag())
                ? item.getName() : item.getName() + ":" + item.getTag());
        vo.setAndroidVersion(item.getAndroidVersion());
        vo.setAndroidVersionLabel(item.getAndroidVersionLabel());
        vo.setImageType(item.getImageType());
        vo.setReleaseType(item.getReleaseType());
        vo.setRemark(item.getRemark());
        return vo;
    }

    /**
     * 平台品牌机型转视图模型。
     *
     * @param item 平台品牌机型
     * @return 品牌机型视图模型
     */
    private CloudPhoneModelVO toModelVo(CloudPhoneModelQueryItem item) {
        CloudPhoneModelVO vo = new CloudPhoneModelVO();
        vo.setCode(item.getCode());
        vo.setName(item.getName());
        vo.setBrand(item.getBrand());
        vo.setBrandLabel(item.getBrandLabel());
        vo.setModel(item.getModel());
        vo.setAndroidVersion(item.getAndroidVersion());
        vo.setAndroidVersionLabel(item.getAndroidVersionLabel());
        vo.setScreenLayoutName(item.getScreenLayoutName());
        vo.setDisplayName(StrUtil.isBlank(item.getCode())
                ? item.getName() : item.getCode() + " · " + item.getName());
        return vo;
    }

    /**
     * 缓存是否过期。
     *
     * @param cacheAt 缓存时间
     * @return 过期返回 true
     */
    private boolean expired(long cacheAt) {
        return System.currentTimeMillis() - cacheAt > cacheMs;
    }
}
