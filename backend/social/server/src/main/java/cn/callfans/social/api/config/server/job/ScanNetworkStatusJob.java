package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.api.enums.MobileNetworkEnum;
import cn.callfans.social.api.config.api.repository.MobileNetworkRepository;
import cn.hutool.core.util.ObjectUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Component
@Slf4j
public class ScanNetworkStatusJob {

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @XxlJob(value = "networkServiceJob")
    public void execute() {
        List<MobileNetwork> mobileNetworks = mobileNetworkRepository.getService().list(new LambdaQueryWrapper<MobileNetwork>()
                .in(MobileNetwork::getNetworkStatus, MobileNetworkEnum.BINDING, MobileNetworkEnum.LEISURE));
        if (ObjectUtil.isEmpty(mobileNetworks)) {
            log.info("网络状态任务为查询到任务信息");
            return;
        }

        List<MobileNetwork> networks = new ArrayList<>();
        log.info("开始处理网络状态任务");
        // 查看网络的到期时间是否过期
        mobileNetworks.forEach(mobileNetwork -> {
            if (mobileNetwork.getExpirationTime().isBefore(LocalDateTime.now())) {
                mobileNetwork.setNetworkStatus(MobileNetworkEnum.ARREARAGE);
                networks.add(mobileNetwork);
            }
        });
        mobileNetworkRepository.getService().updateBatchById(networks);
    }
}
