package cn.callfans.social.api.config.api.dispatch.model.behavior;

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
public class BehaviorPlan {
    private BehaviorConfig config;
    @Builder.Default
    private List<EntrySchedule> entrySchedule = new ArrayList<>();
    @Builder.Default
    private List<ExitSchedule> exitSchedule = new ArrayList<>();
    private DeviceSelectionPlan deviceSelection;
    private String validationMessage;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EntrySchedule {
        private int timeOffsetSeconds;
        private int deviceCount;
        private String description;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ExitSchedule {
        private int timeOffsetSeconds;
        private int deviceCount;
        private String description;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DeviceSelectionPlan {
        private String deviceSource;
        private String extractMode;
        private String returnPoolStrategy;
        private int totalDevicesRequired;
        private String deviceScope;
        private String insufficientScaleAction;
        private boolean scaleInsufficient;
    }

    public BehaviorPlan validate() {
        if (config == null) {
            validationMessage = "行为策略配置为空";
            return this;
        }
        EntryRhythmConfig entry = config.getEntryRhythm();
        if (entry != null && entry.getType() == null) {
            validationMessage = "入场节奏类型未配置，将使用默认 S 型";
        }
        ExitRhythmConfig exit = config.getExitRhythm();
        if (exit != null && exit.getType() == null) {
            validationMessage = "离场节奏类型未配置，将使用默认自然衰减";
        }
        return this;
    }

    public void buildDeviceSelectionPlan() {
        DeviceSelectionConfig ds = config != null ? config.getDeviceSelection() : null;
        EventScaleConfig es = config != null ? config.getEventScale() : null;

        if (ds == null && es == null) return;

        DeviceSelectionPlan plan = new DeviceSelectionPlan();

        if (ds != null) {
            ds.applyDefaults();
            plan.setDeviceSource(ds.getDeviceSource());
            plan.setExtractMode(ds.getExtractMode());
            plan.setReturnPoolStrategy(ds.getReturnPoolStrategy());
        }

        if (es != null) {
            es.applyDefaults();
            plan.setTotalDevicesRequired(es.getTotalDevices());
            plan.setDeviceScope(es.getDeviceScope());
            plan.setInsufficientScaleAction(es.getInsufficientScaleAction());
        }

        int required = es != null ? es.getTotalDevices() : 30;
        EntryRhythmConfig entry = config != null ? config.getEntryRhythm() : null;
        int minForCurve = estimateMinDevices(entry);
        plan.setScaleInsufficient(required < minForCurve);

        deviceSelection = plan;
    }

    private int estimateMinDevices(EntryRhythmConfig entry) {
        if (entry == null) return 1;
        switch (entry.getType()) {
            case S_SHAPE: return 5;
            case LINEAR: return 2;
            case PULSE: return 10;
            default: return 1;
        }
    }

    public void computeEntryTimeline() {
        EntryRhythmConfig entry = config != null ? config.getEntryRhythm() : null;
        if (entry == null) return;

        int total = entry.getTotalDevices() != null ? entry.getTotalDevices() : 0;
        int duration = entry.getTotalDurationSeconds() != null ? entry.getTotalDurationSeconds() : 3600;

        if (total <= 0) return;

        entrySchedule.clear();

        switch (entry.getType()) {
            case S_SHAPE:
                computeLogisticCurve(total, duration, entry);
                break;
            case LINEAR:
                computeLinearCurve(total, duration);
                break;
            case PULSE:
                computeWaveCurve(total, duration, entry);
                break;
        }
    }

    private void computeLogisticCurve(int total, int duration, EntryRhythmConfig entry) {
        double k = entry.getSteepness() != null ? entry.getSteepness() : 6.0 / duration;
        double t0 = entry.getMidpoint() != null ? entry.getMidpoint() : duration / 2.0;

        int prevCumulative = 0;
        for (int t = 1; t <= duration; t++) {
            double cumulative = total / (1 + Math.exp(-k * (t - t0)));
            int current = (int) Math.round(cumulative) - prevCumulative;
            if (current >= 1) {
                entrySchedule.add(EntrySchedule.builder()
                        .timeOffsetSeconds(t)
                        .deviceCount(current)
                        .description("S-curve entry: +" + current + " devices at t=" + t + "s")
                        .build());
                prevCumulative += current;
            }
        }
    }

    private void computeLinearCurve(int total, int duration) {
        double rate = (double) total / duration;
        int cumulative = 0;
        for (int t = 1; t <= duration; t++) {
            int expected = (int) Math.round(rate * t);
            int current = expected - cumulative;
            if (current >= 1) {
                entrySchedule.add(EntrySchedule.builder()
                        .timeOffsetSeconds(t)
                        .deviceCount(current)
                        .description("Linear entry: +" + current + " devices at t=" + t + "s")
                        .build());
                cumulative = expected;
            }
        }
    }

    private void computeWaveCurve(int total, int duration, EntryRhythmConfig entry) {
        int waves = entry.getWaveCount() != null ? entry.getWaveCount() : 3;
        int interval = entry.getWaveIntervalSeconds() != null ? entry.getWaveIntervalSeconds() : duration / (waves + 1);
        int amplitude = entry.getWaveAmplitudeIncrement() != null ? entry.getWaveAmplitudeIncrement() : total / (waves * (waves + 1) / 2);

        int deployed = 0;
        for (int w = 1; w <= waves && deployed < total; w++) {
            int batchCount = Math.min(amplitude * w, total - deployed);
            int timeOffset = w * interval;
            entrySchedule.add(EntrySchedule.builder()
                    .timeOffsetSeconds(timeOffset)
                    .deviceCount(batchCount)
                    .description("Wave " + w + " entry: +" + batchCount + " devices at t=" + timeOffset + "s")
                    .build());
            deployed += batchCount;
        }
    }

    public void computeExitTimeline() {
        ExitRhythmConfig exit = config != null ? config.getExitRhythm() : null;
        if (exit == null) return;

        exitSchedule.clear();

        switch (exit.getType()) {
            case NATURAL_DECAY:
                computeNaturalDecay(exit);
                break;
            case LINEAR_EXIT:
                computeLinearExit(exit);
                break;
            case DIRECT_EXIT:
                computeDirectExit();
                break;
        }
    }

    private void computeNaturalDecay(ExitRhythmConfig exit) {
        int minDelay = exit.getMinDelaySeconds() != null ? exit.getMinDelaySeconds() : 30;
        int maxDelay = exit.getMaxDelaySeconds() != null ? exit.getMaxDelaySeconds() : 120;
        int mid = (minDelay + maxDelay) / 2;
        int stddev = (maxDelay - minDelay) / 4;
        if (stddev <= 0) stddev = 1;

        for (int i = 0; i < 10; i++) {
            int t = mid + (int) (stddev * (i - 5) * 0.5);
            if (t < minDelay) t = minDelay;
            if (t > maxDelay) t = maxDelay;
            exitSchedule.add(ExitSchedule.builder()
                    .timeOffsetSeconds(t)
                    .deviceCount(1)
                    .description("Natural decay exit: -1 device at t=" + t + "s")
                    .build());
        }
    }

    private void computeLinearExit(ExitRhythmConfig exit) {
        int interval = exit.getReleaseIntervalSeconds() != null ? exit.getReleaseIntervalSeconds() : 30;
        int count = exit.getReleaseCount() != null ? exit.getReleaseCount() : 1;
        for (int i = 1; i <= 10; i++) {
            exitSchedule.add(ExitSchedule.builder()
                    .timeOffsetSeconds(i * interval)
                    .deviceCount(count)
                    .description("Linear exit: -" + count + " devices at t=" + (i * interval) + "s")
                    .build());
        }
    }

    private void computeDirectExit() {
        exitSchedule.add(ExitSchedule.builder()
                .timeOffsetSeconds(0)
                .deviceCount(0)
                .description("Direct exit: all devices exit immediately on task completion")
                .build());
    }
}
