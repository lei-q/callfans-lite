package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 矩阵全局统计。三块统计卡的字段各自独立(命名直观、前端 TS 友好)。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class MatrixStatsVO {

    /** 设备统计(对应 UI "设备总览" 卡) */
    private DevicesStatsBlock devices;

    /** 账号统计(对应 UI "账号总览" 卡) */
    private AccountsStatsBlock accounts;

    /** 网络统计(对应 UI "网络总览" 卡) */
    private NetworksStatsBlock networks;

    /**
     * 设备统计:总计 / 可用 / 未启用 / 运行中 / 异常 / 最大并发。
     * <p>口径见 {@code MatrixQueryServiceImpl#buildDeviceStats},全部基于 mobile_device 全表(deleted=0)。
     */
    @Data
    @Accessors(chain = true)
    public static class DevicesStatsBlock {
        /** 设备总数:mobile_device 全表 deleted=0 */
        private long total;

        /**
         * 可用数:通过全部就绪检查(deployed=true 且 isLock=false 且已配置并开启代理)
         * 且最近 7 天内无任务失败。与 {@link #unavailable} / {@link #anomaly} 互斥 3 分。
         * <p>实现:见 {@code MatrixQueryServiceImpl#classifyAvailability}。
         */
        private long available;

        /**
         * 不可用数:结构性不可用(deployed=false / isLock=true / 无代理 / ADB 无响应)。
         * 与 {@link #available} / {@link #anomaly} 互斥 3 分。
         * <p>优先级最高(同一台设备若同时命中 UNAVAILABLE + 近期任务失败,归入 UNAVAILABLE)。
         */
        private long unavailable;

        /**
         * 运行中数:按 {@code social_system_task.task_status=IN_EXECUTION} 的
         * deviceId 去重后的设备数,反映"当前正在执行任务的设备"。
         * <p>口径与 {@code filterDevicesByTaskStatus} 一致。
         */
        private long running;

        /**
         * 异常数:结构 OK(已通过全部就绪检查)但最近 7 天内最近一条 SystemTask=FAIL。
         * 与 {@link #available} / {@link #unavailable} 互斥 3 分。
         * <p>实现:见 {@code MatrixQueryServiceImpl#classifyAvailability}。
         */
        private long anomaly;

        /**
         * 全局并发上限:Σ 各节点 min(节点设备数, imageNum);imageNum 缺省按节点设备数(即不限并发)。
         * <p>关键对齐:设备范围只取"当前节点集合下的设备",与 /page 的 loadDevicesByNode 一致。
         * 这样 mobile_device 里 nodeId 在 arm_nodes 找不到的"孤儿设备"不会被算进并发上限。
         */
        private long maxConcurrency;
    }

    /**
     * 账号统计:总计 / 已绑定 / 未绑定 / 异常。
     * <p>口径见 {@code MatrixQueryServiceImpl#buildAccountStats},基于 social_account 全表(deleted=0)。
     */
    @Data
    @Accessors(chain = true)
    public static class AccountsStatsBlock {
        /** 账号总数 */
        private long total;

        /**
         * 已绑定数:device_id IS NOT NULL。
         */
        private long bound;

        /**
         * 未绑定数:device_id IS NULL。
         */
        private long unbound;

        /**
         * 异常数:risk_level=HIGH(独立统计,不与 bound/unbound 重叠)。
         */
        private long anomaly;
    }

    /**
     * 网络统计:总计 / 正常 / 即将到期 / 离线。
     * <p>口径见 {@code MatrixQueryServiceImpl#buildNetworkStats},基于 social_mobile_network(deleted=0)。
     * <p>字段语义彼此独立:
     * <ul>
     *   <li>normal / offline —— 走真测速(SOCKS5 + curl ipinfo.io/json,与 /network/test 同口径);
     *       每次 /stats 调用都重测,不写 Redis 缓存,与 /network/test 互不污染;
     *       normal + offline = total(全表二分)。</li>
     *   <li>expiringSoon —— 纯按"剩余时间"判定(0 &lt; 剩余 ≤ 15 天 / 21600 分钟),不做真测速,
     *       可以与 normal / offline 重叠(同一个代理既"即将到期"又"测速可用"都计数)。</li>
     * </ul>
     * <p>不再参考 available 字段缓存、不再判断开关 / 是否绑定设备。
     */
    @Data
    @Accessors(chain = true)
    public static class NetworksStatsBlock {
        /** 代理总数 */
        private long total;

        /**
         * 正常数:真测速 available=true 的代理数(无时间条件)。
         * <p>已过期(剩余 ≤ 0)且测速可用,仍计 normal —— "能用"是 normal 的唯一口径,
         * "是否到期"由 expiringSoon 独立反映。
         */
        private long normal;

        /**
         * 即将到期数:0 &lt; 剩余 ≤ 15 天(21600 分钟)的代理数,纯按 expirationTime 与当前时间计算,
         * 不做真测速,可能与 normal / offline 重叠。
         */
        private long expiringSoon;

        /**
         * 离线数:真测速 available=false 的代理数 —— 包括解析失败 / splitLink 返 null /
         * testProxyConnection 返 false / 超时 / 异常的所有"测不过"的情况。
         */
        private long offline;
    }
}