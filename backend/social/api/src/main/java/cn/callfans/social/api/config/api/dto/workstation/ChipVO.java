package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 节点(芯片)行视图模型。对应矩阵网格中的一行。
 * 一行 = 1 个芯片信息格 + N 个槽位卡片(N = image_num)。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class ChipVO {
    /** 节点主键,字符串防 JS 丢精度 */
    private String id;

    /**
     * 芯片类型编码(mobile_arm_server.chip_code),取值与 {@code ArmChipEnum#name()} 一致
     * (如 {@code ARM_3588} / {@code AIBOX_L02} / {@code CLOUD_PHONE})。
     * <p>与筛选项 {@code armChips}、芯片树 {@code chip} 同一口径,前端可直接回传筛选;
     * 节点找不到对应 ARM 服务器时为空串。
     */
    private String chipCode;

    /**
     * 节点编号(mobile_arm_node.node_code),节点维度的业务标识。
     * <p>与 {@link #chipCode}(芯片类型)是两个维度:前者区分同一种芯片下的不同节点。
     */
    private String nodeCode;

    /**
     * 芯片名称(mobile_arm_server.arm_name)
     */
    private String chipName;

    /** 节点 IP 地址,用于运维定位 */
    private String nodeIp;

    /** 镜像区域,标识该节点所属的镜像域 */
    private String mirrorRegion;

    /** Android 系统版本号,取自该节点下设备的 mobile_device.system_version(同节点设备共用镜像) */
    private String androidVersion;

    /** 该芯片查询的设备数(显示"X/Y"的分母)= 节点下设备总数(mobile_device.node_id = node.id 的全部),不随筛选条件变化。
     * <p>原语义为所属 ARM 服务器的并发上限配置(mobile_arm_server.max_concurrency,默认 5),
     * 现改为"芯片查询的设备数",与节点挂载的真实设备容量对齐;
     * 与 {@link #virtualCount} 暂保留为同值(冗余),后续可按前端依赖清理。 */
    private int maxConcurrency;

    /** 虚拟设备总数(显示"X/Y"的分母)= 节点下设备总数(mobile_device.node_id = node.id 的全部),不随筛选条件变化,不封顶。
     * <p>当前与 {@link #maxConcurrency} 同值,保留用于兼容上一轮 (commit 250b4da7) 的前端联调。 */
    private int virtualCount;

    /** 在线设备数(显示"X/Y"的分子)= 节点下 device_status = ONLINE 的设备数,封顶常数 5(业务约定"最多开机 5 个")。
     * <p>封顶值固定为 5,与 {@link #maxConcurrency}(芯片查询的设备数)无关 ——
     * 即使节点挂 50 设备且全部开机,显示也只到 5;不随筛选条件变化。 */
    private int runningConcurrency;

//    /**
//     * 节点 host 级 CPU 占用率(0–100)。
//     * <p>取自 ARM 节点 host 的 {@code top -bn1} 摘要行(由 [chipId] 维度的 5s 缓存),
//     * 反映的是该 ARM 盒子整体的 CPU 占用,而非逐容器/逐 slot。芯片阈值(绿/黄/红)由前端按需上色。
//     * <p>节点离线 / SSH 失败 / top 解析失败时为 {@code null},前端按 null → {@code --} 处理。
//     */
//    private Double cpuUsage;

    /** 槽位列表,长度 = mobile_arm_node.image_num(镜像槽位数),设备不足时尾部为空槽位 */
    private List<SlotVO> slots;
}