package cn.callfans.social.api.config.api.vo.schedule;

import lombok.Data;

import java.util.List;

/**
 * 日程看板板卡负载：一块芯片板卡在给定时间段内的日程任务数。
 * <p>
 * 前端按 {@code level} 给格子着色（0～{@code limit} 档），{@code exceeded=true} 时提示已超过单板卡最大任务数。
 *
 * @author everyBody
 */
@Data
public class ScheduleBoardLoadVO {

    /**
     * 板卡编号（{@code mobile_arm_server.id}）。
     * <p>板卡主键，优先用它与看板/板卡列表匹配；为空时再退化用 {@code nodeIp}。
     */
    private Long armId;

    /**
     * 板卡名称（{@code mobile_arm_server.arm_name}）
     */
    private String armName;

    /**
     * 芯片类型（{@code mobile_arm_server.chip_code}，如 AIBOX_L02 / CLOUD_PHONE）
     */
    private String chipCode;

    /**
     * 板卡节点 IP（{@code mobile_device.node_ip}），仅作为板卡定位的辅助字段
     */
    private String nodeIp;

    /**
     * 统计窗口内该板卡上的日程任务条数。
     * <p>按"日程期次"去重计数：跨时间格的同一任务只算 1 条，用于 tooltip 展示"共 N 条"，
     * 因此它 <b>不等于</b> {@code slots[].taskCount} 之和（后者是占格次数，跨格任务会重复计）。
     */
    private Integer taskCount;

    /**
     * 统计窗口内单格最大任务数（峰值并发），满载/超限判断以此为准。
     */
    private Integer peakTaskCount;

    /**
     * 单板卡同时段最大任务数（固定 5）
     */
    private Integer limit;

    /**
     * 颜色等级：{@code min(peakTaskCount, limit)}，即"最忙的那个时间格"的档位
     */
    private Integer level;

    /**
     * 该板卡上参与统计的账号编号集合。
     * <p>前端用它建立"账号 → 板卡/芯片"的映射，按账号维度上色时无需再查设备。
     */
    private List<String> accountIds;

    /**
     * 时间格明细：把任务数落到具体时间格，前端按 {@code slotStart} 定位周视图时间行。
     */
    private List<ScheduleBoardSlotVO> slots;

    /**
     * 是否存在某个时间格超过最大任务数（{@code peakTaskCount > limit}）
     */
    private Boolean exceeded;
}