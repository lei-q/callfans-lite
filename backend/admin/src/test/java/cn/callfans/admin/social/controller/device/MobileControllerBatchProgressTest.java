package cn.callfans.admin.social.controller.device;

import cn.callfans.mobile.api.service.device.dto.AiboxBatchView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 批次进度视图（T-019）的纯逻辑与 i18n 对齐测试。
 */
class MobileControllerBatchProgressTest {

    private static final List<String> LOCALES = List.of(
            "messages_zh_CN.properties",
            "messages_zh_TW.properties",
            "messages_en_US.properties",
            "messages_th_TH.properties",
            "messages_vi_VN.properties");

    private static final List<Path> I18N_DIRS = List.of(
            Path.of("src/main/resources/i18n"),
            Path.of("admin/src/main/resources/i18n"));

    private static AiboxBatchView.Device device(String id, String state, String reason, String boxMsg) {
        AiboxBatchView.Device d = new AiboxBatchView.Device();
        d.setDeviceId(id);
        d.setState(state);
        d.setReason(reason);
        d.setBoxMsg(boxMsg);
        return d;
    }

    @Test
    @DisplayName("计数不变量：success + failed + running + pending == total，状态区分 running/finished")
    void progressCountersAddUp() {
        List<AiboxBatchView.Device> devices = new ArrayList<>();
        devices.add(device("1", AiboxBatchView.STATE_ONLINE, null, "start success."));
        devices.add(device("2", AiboxBatchView.STATE_WAITING_IP, "waitingIp", "start success."));
        devices.add(device("3", AiboxBatchView.STATE_STARTING, null, null));
        devices.add(device("4", AiboxBatchView.STATE_QUEUED, "boxTaskBlocking", "task is blocking, please wait."));
        devices.add(device("5", AiboxBatchView.STATE_FAILED, "phoneConfigMissing", "config not find phoneSN:58"));

        AiboxBatchView view = AiboxBatchView.of("b1", 5, devices);
        assertEquals(5, view.getTotal());
        assertEquals(2, view.getSuccess());
        assertEquals(1, view.getFailed());
        assertEquals(1, view.getRunning());
        assertEquals(1, view.getPending());
        assertEquals(view.getTotal(), view.getSuccess() + view.getFailed() + view.getRunning() + view.getPending());
        assertEquals(AiboxBatchView.STATUS_RUNNING, view.getStatus());

        AiboxBatchView done = AiboxBatchView.of("b2", 2, List.of(
                device("1", AiboxBatchView.STATE_ONLINE, null, null),
                device("2", AiboxBatchView.STATE_FAILED, "boxRejected", "x")));
        assertEquals(AiboxBatchView.STATUS_FINISHED, done.getStatus());
    }

    @Test
    @DisplayName("批次过期/非法：unknown 视图 total=0")
    void unknownViewIsEmpty() {
        AiboxBatchView view = AiboxBatchView.unknown("missing");
        assertEquals(AiboxBatchView.STATUS_UNKNOWN, view.getStatus());
        assertEquals(0, view.getTotal());
        assertTrue(view.getDevices().isEmpty());
    }

    @Test
    @DisplayName("5 语言 i18n：device.batch.progress.* 键集完全一致且覆盖全部状态")
    void i18nKeysAligned() throws IOException {
        Path dir = I18N_DIRS.stream().filter(Files::isDirectory).findFirst()
                .orElseThrow(() -> new IllegalStateException("i18n 目录不存在: " + I18N_DIRS));
        List<Set<String>> sets = new ArrayList<>();
        for (String locale : LOCALES) {
            sets.add(loadKeys(dir.resolve(locale)));
        }
        Set<String> baseline = sets.get(0);
        for (int i = 1; i < sets.size(); i++) {
            assertEquals(baseline, sets.get(i), LOCALES.get(i) + " 的 device.batch.progress.* 键集不一致");
        }
        List<String> required = List.of(
                "device.batch.progress.title",
                "device.batch.progress.summary",
                "device.batch.progress.state.pending",
                "device.batch.progress.state.starting",
                "device.batch.progress.state.started",
                "device.batch.progress.state.waitingIp",
                "device.batch.progress.state.online",
                "device.batch.progress.state.queued",
                "device.batch.progress.state.failed",
                "device.batch.progress.state.unknown",
                "device.batch.progress.reason.waitingIp");
        for (String key : required) {
            assertTrue(baseline.contains(key), "缺少键: " + key);
        }
    }

    private static Set<String> loadKeys(Path file) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(file);
             InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties.stringPropertyNames().stream()
                .filter(k -> k.startsWith("device.batch.progress."))
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
