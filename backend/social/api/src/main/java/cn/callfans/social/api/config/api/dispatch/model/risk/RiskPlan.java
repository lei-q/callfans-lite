package cn.callfans.social.api.config.api.dispatch.model.risk;

import lombok.Data;
import lombok.Builder;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RiskPlan {
    private RiskConfig config;
    private CircuitBreakerPlan circuitBreaker;
    private DeviceExceptionPlan deviceException;
    @Builder.Default
    private List<String> warnings = new ArrayList<>();

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CircuitBreakerPlan {
        private String conditionType;
        private String conditionDescription;
        private String actionType;
        private String actionDescription;
        private int windowMinutes;
        private double failureRateThreshold;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DeviceExceptionPlan {
        private boolean recordEnabled;
        private boolean excludeEnabled;
        private int failureThreshold;
        private int cooldownMinutes;
        private String recordDescription;
        private String excludeDescription;
    }

    public void build() {
        if (config == null) {
            warnings.add("风控策略配置为空");
            return;
        }

        buildCircuitBreaker();
        buildDeviceException();
        buildAnomalyTypes();
    }

    private void buildCircuitBreaker() {
        CircuitBreakerConfig cb = config.getCircuitBreaker();
        if (cb == null) return;

        String conditionDesc = switch (cb.getConditionType()) {
            case "FAILURE_RATE_ONLY" -> "仅失败率触发: 最近" + cb.getWindowMinutes()
                    + "分钟失败率 ≥ " + (cb.getFailureRateThreshold() * 100) + "%";
            case "PLATFORM_SIGNAL_ONLY" -> "仅平台信号触发: 验证码/限登/批量异常检测";
            default -> "失败率+平台信号触发: 最近" + cb.getWindowMinutes()
                    + "分钟失败率 ≥ " + (cb.getFailureRateThreshold() * 100)
                    + "% 或检测到平台风控信号";
        };

        String actionDesc = switch (cb.getActionType()) {
            case "GLOBAL_PAUSE" -> "全局暂停: 停止新指令，已入场设备保持不动";
            case "GLOBAL_EXIT" -> "全局自然退出: 取消未完成任务，已在场设备按自然衰减离场，事件置为失败";
            case "GRADE_HANDLING" -> "分级处理: 按设备失败率分组，≥阈值暂停该组";
            case "GLOBAL_PAUSE_DECAY_EXIT" -> "全局暂停+衰减离场: 停止新指令，已在场设备按自然衰减离场";
            default -> "全局暂停+衰减离场: 停止新指令，已在场设备按自然衰减离场";
        };

        circuitBreaker = CircuitBreakerPlan.builder()
                .conditionType(cb.getConditionType())
                .conditionDescription(conditionDesc)
                .actionType(cb.getActionType())
                .actionDescription(actionDesc)
                .windowMinutes(cb.getWindowMinutes())
                .failureRateThreshold(cb.getFailureRateThreshold())
                .build();
    }

    private void buildDeviceException() {
        DeviceExceptionConfig de = config.getDeviceException();
        if (de == null) return;

        String recordDesc = de.getRecordEnabled()
                ? "失败≥" + de.getFailureThreshold() + "次的设备标记为冷却，"
                + de.getCooldownMinutes() + "分钟后自动恢复"
                : "设备异常记录已禁用";

        String excludeDesc = de.getExcludeEnabled()
                ? "失败≥" + de.getFailureThreshold() + "次的设备移出可用池，需手动解除"
                : "设备排除已禁用";

        deviceException = DeviceExceptionPlan.builder()
                .recordEnabled(de.getRecordEnabled())
                .excludeEnabled(de.getExcludeEnabled())
                .failureThreshold(de.getFailureThreshold())
                .cooldownMinutes(de.getCooldownMinutes())
                .recordDescription(recordDesc)
                .excludeDescription(excludeDesc)
                .build();
    }

    private void buildAnomalyTypes() {
        if (config.getAnomalyTypes() != null) {
            for (AnomalyTypeConfig at : config.getAnomalyTypes()) {
                if (Boolean.FALSE.equals(at.getEnabled())) continue;
                warnings.add("异常类型 [" + at.getType() + "] 触发动作: " + at.getTriggerAction());
            }
        }
        if (config.getDetectionRules() != null) {
            for (AnomalyTypeConfig dt : config.getDetectionRules()) {
                if (Boolean.FALSE.equals(dt.getEnabled())) continue;
                warnings.add("检测规则 [" + dt.getType() + "] 触发动作: " + dt.getTriggerAction());
            }
        }
    }
}
