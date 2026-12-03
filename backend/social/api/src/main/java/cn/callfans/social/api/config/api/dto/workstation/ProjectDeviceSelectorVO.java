package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 项目矩阵总览 · 设备选择面板视图(选中态查询结果)。
 * <p>"取消选择/下一步操作"弹窗的数据源:仅按设备 ID 集合返回面板所需数据,
 * 不做智能补选、不做持久化,纯查询接口。补选逻辑独立接口处理。
 *
 * @author lja
 * @since 2026-09-04
 */
@Data
@Accessors(chain = true)
public class ProjectDeviceSelectorVO {

    // ============ 顶部统计 ============

    /** 入参设备 ID 命中条数(去除入参里 DB 不存在的 ID) */
    private int selectedCount;

    /** 入参中"可用"设备数(同时满足 deployed=true / device_status=ONLINE / isLock=false / 已配置且开启代理) */
    private int availableCount;

    /** 入参中"不可用"设备数 */
    private int unavailableCount;

    /** 入参中"最近一条 SystemTask 为 FAIL"的设备数(最近 7 天窗口) */
    private int failedLastTaskCount;

    /** 该范围最大并发 = 入参设备跨的 distinct nodeId 数 × 5(每芯片并发上限 5,业务固定值) */
    private int maxConcurrency;

    // ============ 网格(chip × slot) ============

    /**
     * 每个 chip 一行,按 nodeCode 升序。每个 chip 的 slots 长度固定 = imageNum
     * (镜像槽位数,前端按这个铺底);入参设备集合只放在芯片的若干 slot 上,
     * 其余 slot 留空。
     * <ul>
     *   <li>selected=true   → 该 slot 上有入参设备</li>
     *   <li>selected=false  → 空 slot</li>
     * </ul>
     */
    private List<ProjectChipGroupVO> chips;
}
