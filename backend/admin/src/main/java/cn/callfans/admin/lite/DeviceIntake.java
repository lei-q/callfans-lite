package cn.callfans.admin.lite;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 「设备录入 · 真机」的待确认登记：adb 检测到、但用户还没确认录入平台的设备先放在这里。
 * <p>
 * 以前检测到真机就直接写进 {@code mobile_device}，现在改为先提示；用户点「录入」才落库。
 * 拒绝过的设备在拔掉（从 adb 列表消失）之前不再提示，重新插入会再次询问。
 * <p>
 * 纯内存、无依赖：调用方（{@link LiteAdbDeviceService}）负责加锁和 adb 交互，便于单测。
 */
public class DeviceIntake {

    /** 一台已检测到、等待用户确认的设备。 */
    public record Candidate(String serial, String name, String brand, String manufacturer, String model,
                            String android, String resolution, String battery, boolean lan, long firstSeen) {

        /** 落库时用的设备详情（字段名与 {@code mobile_device} 的取值口径一致）。 */
        public Map<String, String> info() {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("brand", brand);
            m.put("manufacturer", manufacturer);
            m.put("model", model);
            m.put("android", android);
            m.put("size", resolution);
            m.put("battery", battery);
            return m;
        }
    }

    private final Map<String, Candidate> pending = new LinkedHashMap<>();
    private final Set<String> ignored = new LinkedHashSet<>();

    /** 检测到一台尚未录入的设备。已拒绝的设备不进入待确认列表。返回是否为新出现的待确认项。 */
    public boolean detected(Candidate c) {
        if (c == null || ignored.contains(c.serial())) return false;
        return pending.putIfAbsent(c.serial(), c) == null;
    }

    public boolean isIgnored(String serial) { return ignored.contains(serial); }

    public boolean contains(String serial) { return pending.containsKey(serial); }

    /** 设备已不在 adb 列表里：移出待确认列表，同时忘掉拒绝记录（下次插入重新询问）。 */
    public void absent(String serial) {
        pending.remove(serial);
        ignored.remove(serial);
    }

    /** 用户同意录入：从待确认列表取出。 */
    public Candidate accept(String serial) { return pending.remove(serial); }

    /** 用户拒绝：拔掉之前不再提示。 */
    public void ignore(String serial) {
        pending.remove(serial);
        ignored.add(serial);
    }

    /** 设备已经在平台里：从待确认/拒绝记录里清掉。 */
    public void recorded(String serial) {
        pending.remove(serial);
        ignored.remove(serial);
    }

    public List<Candidate> pending() { return new ArrayList<>(pending.values()); }

    /** 当前待确认与已拒绝的全部序列号，用于清理已经拔掉的设备。 */
    public Collection<String> serials() {
        Set<String> all = new LinkedHashSet<>(pending.keySet());
        all.addAll(ignored);
        return all;
    }
}