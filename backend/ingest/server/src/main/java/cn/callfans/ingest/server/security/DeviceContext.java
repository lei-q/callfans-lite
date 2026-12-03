package cn.callfans.ingest.server.security;

/**
 * 当前请求设备上下文（ThreadLocal）
 * Filter 层解析 X-Device-Id 头后 set；Controller/Service 按需取；请求结束后 remove。
 */
public final class DeviceContext {

    private static final ThreadLocal<String> DEVICE_ID_HOLDER = new ThreadLocal<>();

    private DeviceContext() {}

    public static void setDeviceId(String deviceId) {
        DEVICE_ID_HOLDER.set(deviceId);
    }

    public static String getDeviceId() {
        return DEVICE_ID_HOLDER.get();
    }

    public static void clear() {
        DEVICE_ID_HOLDER.remove();
    }
}
