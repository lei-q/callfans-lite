package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.dto.network.MobileNetworkTestDTO;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.api.enums.MobileNetworkEnum;
import cn.callfans.social.api.config.api.repository.MobileNetworkRepository;
import cn.callfans.social.api.config.api.service.network.NetworkService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/**
 * 代理可用性定时检测
 * <p>
 * 每 10 分钟对处于「已绑定 / 空闲」状态的代理执行一次连通性检测，
 * 检测结果由 {@link NetworkService#testNetwork} 写入 Redis（network:test:result），
 * 代理列表接口读取该缓存回填 available 字段。
 * <p>
 * 批量检测遇到异常时降级为逐条检测，避免单条不可达拖垮整批。
 */
@Component
@Slf4j
public class ProxyDetectJob {

    /** 每批检测数量 */
    private static final int DETECT_BATCH_SIZE = 20;

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @Resource
    private NetworkService networkService;

    @Scheduled(cron = "0 0/10 * * * ?")
    public void execute() {
        List<MobileNetwork> networks = mobileNetworkRepository.getService().list(
                new LambdaQueryWrapper<MobileNetwork>()
                        .in(MobileNetwork::getNetworkStatus, MobileNetworkEnum.BINDING, MobileNetworkEnum.LEISURE));
        if (Objects.isNull(networks) || networks.isEmpty()) {
            log.info("代理检测任务：没有需要检测的代理");
            return;
        }

        List<String> ids = networks.stream()
                .map(MobileNetwork::getId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .toList();

        log.info("代理检测任务开始，共 {} 条", ids.size());
        int success = 0;
        int failed = 0;
        for (int from = 0; from < ids.size(); from += DETECT_BATCH_SIZE) {
            List<String> batch = ids.subList(from, Math.min(from + DETECT_BATCH_SIZE, ids.size()));
            if (detect(batch)) {
                success += batch.size();
                continue;
            }
            log.warn("代理检测任务：批量失败，降级逐条检测 {} 条", batch.size());
            for (String id : batch) {
                if (detect(List.of(id))) {
                    success++;
                } else {
                    failed++;
                }
            }
        }
        log.info("代理检测任务结束：成功 {} 条，失败 {} 条", success, failed);
    }

    /**
     * 检测一批代理，异常时返回 false 由调用方降级
     */
    private boolean detect(List<String> ids) {
        try {
            MobileNetworkTestDTO dto = new MobileNetworkTestDTO();
            dto.setIds(ids);
            networkService.testNetwork(dto);
            return true;
        } catch (Exception e) {
            log.warn("代理检测任务异常 ids={}: {}", ids, e.getMessage());
            return false;
        }
    }
}