package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DeviceIntakeTest {

    private static DeviceIntake.Candidate candidate(String serial) {
        return new DeviceIntake.Candidate(serial, "Pixel 7", "google", "Google", "Pixel 7",
                "14", "1080x2400", "88%", false, 1L);
    }

    @Test void detectsOnceAndKeepsDetails() {
        DeviceIntake intake = new DeviceIntake();
        assertTrue(intake.detected(candidate("R58M1")));
        assertFalse(intake.detected(candidate("R58M1")));
        assertEquals(1, intake.pending().size());
        assertEquals("Pixel 7", intake.pending().get(0).name());
        assertEquals("Google Pixel 7", LiteAdbDeviceService.category(intake.pending().get(0).info()));
    }

    @Test void ignoreHidesUntilUnplugged() {
        DeviceIntake intake = new DeviceIntake();
        intake.detected(candidate("R58M1"));
        intake.ignore("R58M1");
        assertTrue(intake.pending().isEmpty());
        assertTrue(intake.isIgnored("R58M1"));
        // 还插着：不再提示
        assertFalse(intake.detected(candidate("R58M1")));
        // 拔掉后忘掉拒绝记录，重新插入会再问
        intake.absent("R58M1");
        assertFalse(intake.isIgnored("R58M1"));
        assertTrue(intake.detected(candidate("R58M1")));
    }

    @Test void acceptRemovesCandidate() {
        DeviceIntake intake = new DeviceIntake();
        intake.detected(candidate("R58M1"));
        DeviceIntake.Candidate c = intake.accept("R58M1");
        assertNotNull(c);
        assertEquals("R58M1", c.serial());
        assertTrue(intake.pending().isEmpty());
        assertNull(intake.accept("R58M1"));
    }

    @Test void alreadyRecordedClearsPendingAndIgnore() {
        DeviceIntake intake = new DeviceIntake();
        intake.detected(candidate("R58M1"));
        intake.recorded("R58M1");
        assertTrue(intake.pending().isEmpty());
        assertFalse(intake.isIgnored("R58M1"));
    }

    @Test void absentOnlyAffectsThatDevice() {
        DeviceIntake intake = new DeviceIntake();
        intake.detected(candidate("A"));
        intake.detected(candidate("B"));
        intake.absent("A");
        assertEquals(1, intake.pending().size());
        assertEquals("B", intake.pending().get(0).serial());
        assertEquals(1, intake.serials().size());
    }

    @Test void candidateInfoIsDatabaseFriendly() {
        Map<String, String> info = candidate("X").info();
        assertEquals("Pixel 7", info.get("model"));
        assertEquals("14", info.get("android"));
        assertEquals("88%", info.get("battery"));
    }
}