package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LiteAdbDeviceServiceTest {
    @Test void parsesDeviceList() {
        String out = "* daemon not running; starting now at tcp:5037\n* daemon started successfully\nList of devices attached\n"
                + "R58M123ABC             device usb:1-1 product:o1sxxx model:SM_G991B device:o1s transport_id:2\n"
                + "192.168.1.20:5555      device product:x model:Pixel_7 device:panther transport_id:3\n"
                + "0123456789             unauthorized usb:1-2 transport_id:4\n"
                + "emulator-5554          offline transport_id:5\n\n";
        List<LiteAdbDeviceService.AdbDevice> d = LiteAdbDeviceService.parseDevices(out);
        assertEquals(4, d.size());
        assertEquals("R58M123ABC", d.get(0).serial());
        assertEquals("device", d.get(0).state());
        assertEquals("SM_G991B", d.get(0).attrs().get("model"));
        assertEquals("192.168.1.20:5555", d.get(1).serial());
        assertEquals("unauthorized", d.get(2).state());
        assertEquals("offline", d.get(3).state());
    }

    @Test void emptyOutput() {
        assertTrue(LiteAdbDeviceService.parseDevices("List of devices attached\n\n").isEmpty());
    }

    @Test void wmSizePrefersOverride() {
        assertEquals("1080x2400", LiteAdbDeviceService.parseWmSize("Physical size: 1080x2400\n"));
        assertEquals("720x1600", LiteAdbDeviceService.parseWmSize("Physical size: 1080x2400\nOverride size: 720x1600\n"));
        assertNull(LiteAdbDeviceService.parseWmSize("error"));
    }

    @Test void batteryLevel() {
        assertEquals(87, LiteAdbDeviceService.parseBattery("Current Battery Service state:\n  AC powered: false\n  level: 87\n  scale: 100\n"));
        assertNull(LiteAdbDeviceService.parseBattery("nothing"));
    }

    @Test void serialWhitelistRejectsShellMetacharacters() {
        for (String bad : new String[]{"a;rm -rf /", "a b", "$(id)", "a`b", "../x", ""}) assertFalse(LiteAdbDeviceService.SERIAL.matcher(bad).matches(), bad);
        for (String ok : new String[]{"R58M123ABC", "192.168.1.20:5555", "emulator-5554"}) assertTrue(LiteAdbDeviceService.SERIAL.matcher(ok).matches(), ok);
    }

    @Test void categoryJoinsBrandAndModel() {
        assertEquals("Google Pixel 7", LiteAdbDeviceService.category(java.util.Map.of("brand", "google", "model", "Pixel 7")));
        assertEquals("HONOR 50", LiteAdbDeviceService.category(java.util.Map.of("brand", "honor", "model", "HONOR 50")));
        assertEquals("Pixel 7", LiteAdbDeviceService.category(java.util.Map.of("model", "Pixel 7")));
    }
}
