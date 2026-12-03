package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryRequest;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 云机板卡编码解析器。
 * <p>
 * 云平台的 ADB 并发额度是按板卡给的，建隧道时要带上板卡编码才能正确分组统计
 * （见 {@link CloudAdbTunnelManager#ensureTunnel}）。平台没有「按云机编号查板卡」的接口，
 * 只能从云机列表里取，这里做一份短 TTL 的内存缓存，避免每次查应用都滚动拉全量云机。
 * <p>
 * 这里直接调云平台接口取云机列表，不走 {@code CloudPhoneDeviceService}：
 * 后者依赖设备服务，而设备服务又依赖本解析器，会形成 Spring 循环依赖导致容器起不来。
 * <p>
 * 取不到时返回 {@code null}，隧道会落到「未知板卡」额度组，行为与保活任务一致。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneBoardCodeResolver {

    /**
     * 缓存有效期（毫秒）
     */
    private static final long CACHE_TTL_MS = Duration.ofMinutes(5).toMillis();

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    /**
     * 云机编号 → 板卡编码
     */
    private volatile Map<String, String> boardCodeCache = Map.of();

    /**
     * 缓存生成时间
     */
    private volatile long cacheTime;

    /**
     * 取云机所在板卡的编码。
     *
     * @param phoneCode 云机编号
     * @return 板卡编码；取不到返回 null
     */
    public String resolveBoardCode(String phoneCode) {
        if (StrUtil.isBlank(phoneCode)) {
            return null;
        }
        Map<String, String> cache = boardCodeCache;
        if (isCacheFresh() && cache.containsKey(phoneCode)) {
            return cache.get(phoneCode);
        }
        try {
            List<CloudPhoneQueryItem> phones = cloudApiService.scrollAll(scroller -> cloudClient.queryPhones(
                    CloudPhoneQueryRequest.builder().scroller(scroller).build()));
            Map<String, String> fresh = new HashMap<>();
            if (CollUtil.isNotEmpty(phones)) {
                for (CloudPhoneQueryItem phone : phones) {
                    if (StrUtil.isNotBlank(phone.getPhoneCode()) && StrUtil.isNotBlank(phone.getBoardCode())) {
                        fresh.put(phone.getPhoneCode(), phone.getBoardCode());
                    }
                }
            }
            boardCodeCache = Map.copyOf(fresh);
            cacheTime = System.currentTimeMillis();
            return boardCodeCache.get(phoneCode);
        } catch (Exception e) {
            // 平台查不到不影响主流程：额度按「未知板卡」组统计即可
            log.warn("查询云机[{}]的板卡编码失败：{}", phoneCode, e.getMessage());
            return cache.get(phoneCode);
        }
    }

    /**
     * 缓存是否还有效。
     *
     * @return true 表示缓存可用
     */
    private boolean isCacheFresh() {
        return System.currentTimeMillis() - cacheTime < CACHE_TTL_MS;
    }
}
