package cn.callfans.admin.lite;

import cn.callfans.framework.cloud.CloudConfigStore;
import cn.callfans.commons.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.*;

class LiteCloudSettingsTest {
    @Test
    void storeWrites0600AndNeverLeaksSecretInView(@TempDir Path home) throws Exception {
        var store = new CloudConfigStore(home);
        var c = new CloudConfigStore.Config();
        c.accessKey = "AKIAEXAMPLEKEY000000001"; c.secretKey = "S".repeat(43); c.adbEnabled = true;
        store.save(c);
        if (java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(store.file())));
        var ctl = new LiteCloudSettingsController(new MockEnvironment(), store);
        var v = ctl.view();
        assertEquals(Boolean.TRUE, v.get("secretConfigured"));
        assertFalse(v.toString().contains("S".repeat(10)), "SK 不能出现在视图里");
        assertFalse(v.get("accessKey").toString().contains("EXAMPLEKEY0000"), "AK 只露头尾");
        assertEquals("https://openapi.vmaos.com", v.get("baseUrl"));
        assertEquals(Boolean.TRUE, v.get("pendingRestart"), "保存了但进程还没采用 → 待重启");
    }

    @Test
    void insecureFileIsRejected(@TempDir Path home) throws Exception {
        var store = new CloudConfigStore(home);
        store.save(new CloudConfigStore.Config());
        if (!java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) return;
        Files.setPosixFilePermissions(store.file(), PosixFilePermissions.fromString("rw-r--r--"));
        assertEquals(CloudConfigStore.State.INSECURE, store.load().state());
    }

    @Test
    void baseUrlAndKeyValidation() {
        assertEquals("https://openapi.vmaos.com", LiteCloudSettingsController.checkedBaseUrl("https://openapi.vmaos.com/"));
        assertEquals("http://127.0.0.1:9000", LiteCloudSettingsController.checkedBaseUrl("http://127.0.0.1:9000"));
        assertThrows(BusinessException.class, () -> LiteCloudSettingsController.checkedBaseUrl("http://evil.example.com"));
        assertThrows(BusinessException.class, () -> LiteCloudSettingsController.checkedBaseUrl("https://u:p@host.com"));
        assertThrows(BusinessException.class, () -> LiteCloudSettingsController.checkedKey("a b", "AK"));
        assertThrows(BusinessException.class, () -> LiteCloudSettingsController.checkedKey("中文", "SK"));
        assertEquals("AKIA…0001", LiteCloudSettingsController.maskAk("AKIAEXAMPLEKEY000000001".substring(0, 4) + "xxxxxxxx0001"));
    }
}
