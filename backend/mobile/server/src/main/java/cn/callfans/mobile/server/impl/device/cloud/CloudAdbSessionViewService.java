package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.server.impl.device.cloud.vo.CloudAdbSessionVO;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 云平台 ADB 会话的查询与回收。
 * <p>
 * 租户的 ADB 并发额度是有限的（平台控制台顶部的「租户并发 5/5」就是这个额度），
 * 额度被残留会话占满时，平台会以 {@code HTTP 409 ADB 并发额度已用完} 拒绝新建会话，
 * 于是「怎么重试都连不上」。这里把租户当前的会话列出来，让人一眼看清
 * **额度被谁占着、哪几条是可以安全回收的残留**，并提供一键回收。
 * <p>
 * 回收规则与保活任务内部一致：传输在线的（有人正用）不动、刚创建不久的不动，
 * 其余（离线且超过宽限期）才作废。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudAdbSessionViewService {

    /**
     * 会话状态：0 待连接、1 连接中（含重连等待）、2 中断、3 取消
     */
    private static final List<String> STATUS_LABELS = List.of("待连接", "连接中", "中断", "已取消");

    /**
     * 传输状态：0 离线、1 在线、2 等待重连
     */
    private static final List<String> TRANSPORT_LABELS = List.of("离线", "在线", "等待重连");

    @Resource
    private CloudAdbSessionService sessionService;

    @Resource
    private CloudAdbTunnelManager tunnelManager;

    /**
     * 查询当前租户的 ADB 会话。
     *
     * @param phoneCode 云机业务编号，为空表示查全部
     * @return 会话列表
     */
    public List<CloudAdbSessionVO> listSessions(String phoneCode) {
        List<CloudAdbSessionItem> items = sessionService.listSessions(phoneCode);
        List<CloudAdbSessionVO> result = new ArrayList<>();
        if (CollUtil.isEmpty(items)) {
            return result;
        }
        for (CloudAdbSessionItem item : items) {
            if (item == null) {
                continue;
            }
            boolean alive = isAlive(item);
            boolean online = item.getTransportState() != null && item.getTransportState() == 1;
            result.add(CloudAdbSessionVO.builder()
                    .id(item.getId())
                    .phoneCode(item.getPhoneCode())
                    .status(item.getStatus())
                    .statusLabel(label(STATUS_LABELS, item.getStatus()))
                    .transportState(item.getTransportState())
                    .transportLabel(label(TRANSPORT_LABELS, item.getTransportState()))
                    .controlState(item.getControlState())
                    .connectExpiresAt(item.getConnectExpiresAt())
                    .channelExpiresAt(item.getChannelExpiresAt())
                    .hardExpiresAt(item.getHardExpiresAt())
                    .firstConnectedAt(item.getFirstConnectedAt())
                    .terminatedAt(item.getTerminatedAt())
                    .connected(StrUtil.isNotBlank(item.getFirstConnectedAt()))
                    .occupyingQuota(alive)
                    // 传输在线说明有客户端正用着这条会话，不能动
                    .reclaimable(alive && !online && StrUtil.isBlank(item.getTerminatedAt()))
                    .build());
        }
        return result;
    }

    /**
     * 回收没人使用的残留会话，释放租户的并发额度。
     *
     * @param phoneCode 云机业务编号，为空表示回收整个租户的
     * @return 回收掉的会话数量
     */
    public int reclaimStaleSessions(String phoneCode) {
        int released = tunnelManager.reclaimStaleSessions(phoneCode);
        log.info("回收残留 ADB 会话完成，云机编号[{}]，共回收 [{}] 条", phoneCode, released);
        return released;
    }

    /**
     * 会话是不是还活着（活着才占并发额度）。
     *
     * @param item 会话
     * @return true 表示还活着
     */
    private boolean isAlive(CloudAdbSessionItem item) {
        Integer status = item.getStatus();
        return status == null || status == 0 || status == 1;
    }

    /**
     * 取状态名称。
     *
     * @param labels 状态名称表
     * @param value  状态值
     * @return 状态名称，未知状态返回空
     */
    private String label(List<String> labels, Integer value) {
        if (value == null || value < 0 || value >= labels.size()) {
            return null;
        }
        return labels.get(value);
    }
}
