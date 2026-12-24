package cn.callfans.mobile.api.service.device.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * AIBOX 批量开机的批次进度视图（只读）。
 *
 * <p>背景：批量开机接口不再阻塞等盒子返回（实测 start 成功时盒子 ip 仍为空，
 * 要几分钟才回填），改为"立即受理 + 进度轮询"。本类是该接口返回给前端的快照。</p>
 *
 * <p>计数口径（不变量：{@code success + failed + running + pending == total}）：
 * <ul>
 *     <li>{@code pending}：pending / queued（排队等槽位、等盒子锁、盒子忙）</li>
 *     <li>{@code running}：starting（start 已下发，等盒子回包）</li>
 *     <li>{@code success}：started / waitingIp / online（盒子已受理 start，含等 ip 回填）</li>
 *     <li>{@code failed}：failed（盒子明确拒绝或不可达）</li>
 * </ul>
 */
@Data
public class AiboxBatchView {

    /** 已创建，尚未挑槽 */
    public static final String STATE_PENDING = "pending";
    /** start 已下发，等盒子回包 */
    public static final String STATE_STARTING = "starting";
    /** 盒子回 code=0（start success），但设备还不可用 */
    public static final String STATE_STARTED = "started";
    /** 盒子已启动，等 ip 回填 */
    public static final String STATE_WAITING_IP = "waitingIp";
    /** ip 已回填并落库，投屏可用 */
    public static final String STATE_ONLINE = "online";
    /** 排队中（无空闲槽位 / 等盒子锁 / 盒子忙） */
    public static final String STATE_QUEUED = "queued";
    /** 失败（盒子拒绝 / 不可达 / 设备不存在） */
    public static final String STATE_FAILED = "failed";
    /** 进度不可读（Redis 异常或批次已过期） */
    public static final String STATE_UNKNOWN = "unknown";

    public static final String STATUS_RUNNING = "running";
    public static final String STATUS_FINISHED = "finished";
    public static final String STATUS_UNKNOWN = "unknown";

    private String batchId;
    private int total;
    private int success;
    private int failed;
    private int running;
    private int pending;
    private String status;
    private List<Device> devices;

    /**
     * 单台设备的进度。
     * <p>{@code boxMsg} 是盒子回包原文（仅去掉换行/制表符），用于排障；
     * {@code reason} 是稳定原因码，供前端出多语言文案。
     */
    @Data
    public static class Device {
        private String deviceId;
        private String state;
        private String reason;
        private String boxMsg;
        private String vmSN;
        private String deviceIp;
        private Long updatedAt;
    }

    public static AiboxBatchView of(String batchId, int total, List<Device> devices) {
        AiboxBatchView view = new AiboxBatchView();
        view.setBatchId(batchId);
        view.setTotal(total);
        view.setDevices(devices == null ? new ArrayList<>() : devices);
        int success = 0;
        int failed = 0;
        int running = 0;
        int pending = 0;
        for (Device device : view.getDevices()) {
            String state = device.getState();
            if (STATE_FAILED.equals(state)) {
                failed++;
            } else if (STATE_ONLINE.equals(state) || STATE_STARTED.equals(state)
                    || STATE_WAITING_IP.equals(state)) {
                success++;
            } else if (STATE_STARTING.equals(state)) {
                running++;
            } else {
                // pending / queued / 未知状态一律算"还没开始"
                pending++;
            }
        }
        view.setSuccess(success);
        view.setFailed(failed);
        view.setRunning(running);
        view.setPending(pending);
        view.setStatus(running + pending > 0 ? STATUS_RUNNING : STATUS_FINISHED);
        return view;
    }

    public static AiboxBatchView unknown(String batchId) {
        AiboxBatchView view = new AiboxBatchView();
        view.setBatchId(batchId);
        view.setStatus(STATUS_UNKNOWN);
        view.setDevices(new ArrayList<>());
        return view;
    }
}
