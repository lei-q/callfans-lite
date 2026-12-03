package cn.callfans.social.api.config.api.service.workstation;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.social.api.config.api.dto.workstation.ChipTreeVO;
import cn.callfans.social.api.config.api.dto.workstation.ChipVO;
import cn.callfans.social.api.config.api.dto.workstation.DeviceDetailVO;
import cn.callfans.social.api.config.api.dto.workstation.MatrixOverviewPageVO;
import cn.callfans.social.api.config.api.dto.workstation.MatrixStatsVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectDeviceFillVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectDeviceSelectorVO;
import cn.callfans.social.api.config.api.req.OverviewQueryDTO;
import cn.callfans.social.api.config.api.req.ProjectDeviceFillQuery;
import cn.callfans.social.api.config.api.req.ProjectDeviceSelectorQuery;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import java.util.List;

/**
 * 矩阵总览查询服务。
 *
 * @author lja
 * @since 2026-08-27
 */
public interface IMatrixQueryService {

    /**
     * 获取矩阵总览视图({@link MatrixOverviewPageVO}&lt;{@link ChipVO}&gt;)。
     * <p>
     * records 是当前页的 chip 行;total 是 DB 层 ArmNodes 分页总数;响应体额外携带
     * {@code filteredMaxConcurrency} / {@code filteredRunning} 两个"当前筛选下"的聚合字段,
     * 前端无需再请求 {@link #getStats()} 即可在卡片上展示"筛选后"统计。
     * <p>
     * 设备卡附加字段:hasPermission / runtime / availability / taskSummary 由后端派生,
     * 详见 {@link cn.callfans.social.api.config.api.dto.workstation.DeviceVO}。
     *
     * @param query        查询参数(分页 + 筛选)
     * @param currentUserId 当前登录用户 ID;为 null 时视为"不过滤权限"(管理员/调试用),所有
     *                      设备的 hasPermission = true
     * @throws cn.callfans.commons.exception.BusinessException 参数非法
     */
    MatrixOverviewPageVO<ChipVO> getOverview(OverviewQueryDTO query, String currentUserId);

    /**
     * 兼容旧调用方的 {@link #getOverview(OverviewQueryDTO, String)} 转发。
     * <p>{@code currentUserId = null} 表示不过滤权限,所有设备均视为有权限。
     *
     * @deprecated 请改用 {@link #getOverview(OverviewQueryDTO, String)}
     */
    @Deprecated
    default MatrixOverviewPageVO<ChipVO> getOverview(OverviewQueryDTO query) {
        return getOverview(query, null);
    }

    /** 仅返回 stats 三块(用于 1Hz 轮询) */
    MatrixStatsVO getStats();

    /**
     * 芯片类型 → 节点 二级菜单(矩阵总览筛选条件用)。
     * <p>固定按 {@link ArmChipEnum#values()} 顺序产出全部 chip 项,每项的 {@code nodes} 可能为空列表
     * (代表该芯片类型下暂无挂载节点 / 设备);传 {@code chip} 参数时只产出该 chip 的一项。
     * <p>节点 ID 为 {@code mobile_arm_node.id} 字符串,前端选中节点后回填到
     * {@link OverviewQueryDTO#setChipNodeIds(List)} 用于矩阵查询。
     * <p>一次性拉 armServer / armNodes / mobileDevice 三表,Java 端按
     * {@code chipCode → armId → nodeId} 三级聚合,无 N+1。
     *
     * @param chip 可选;非空时只返回该 chip 的一项,null 时返回全量 chip 项
     * @return 芯片类型 → 节点 二级菜单,顺序固定(ARM_3588 → ARM_3399 → REAL_MOBILE → C_ARM_392000 → AIBOX_L02)
     */
    List<ChipTreeVO> listChipTree(ArmChipEnum chip);

    /**
     * 强制刷新 stats 缓存(清掉 Caffeine,下次 getStats 重新查 DB)。
     * 对应 UI "数据卡右上角"刷新按钮。
     */
    void refreshStats();

    /**
     * 单台设备详情(右栏)。
     *
     * @throws cn.callfans.commons.exception.BusinessException 设备不存在
     */
    DeviceDetailVO getDeviceDetail(String deviceId);

    /**
     * 列出项目绑定的设备 ID 集合(扁平,无 chip / 节点信息)。
     * <p>走 {@code social_workstation_project_slot}({@code ProjectSlot.@TableLogic deleted}
     * 自动过滤软删),仅取非空 {@code deviceId}。项目不存在 / 无绑定时返回空列表。
     *
     * @param projectId 项目 ID(字符串,内部按 Long 解析;非法 ID 返回空列表)
     * @return 设备 ID 集合,保持 DB 返回顺序,不去重
     */
    List<String> listProjectDeviceIds(String projectId);

    /**
     * 项目矩阵总览 · 设备选择面板预览(选中态 + 智能补选结果)。
     * <p>供"取消选择/下一步操作"弹窗使用:基于已选 + 备选集合,按"可用 &gt; 不同芯片分散
     * &gt; 芯片并发上限"三条优先级补到 {@code fillCount} 台,装配 chip × slot 网格。
     * <ul>
     *   <li>fillCount=0 / 缺失 → 不补选,只按已选装配</li>
     *   <li>补齐 → hint="已补齐到 N 台"</li>
     *   <li>候选不足 → hint="当前筛选条件已全选,无更多可用设备"</li>
     * </ul>
     * 不会持久化任何状态,纯计算接口。
     *
     * @param query 设备选择查询参数:
     *              <ul>
     *                <li>selected — 已选设备 ID(csv);可空</li>
     *                <li>candidates — 备选设备 ID(csv);可空</li>
     *                <li>fillCount — 智能补选目标数;可空 / 0 = 不补选</li>
     *              </ul>
     * @return 顶部统计 + chip × slot 网格
     */
    ProjectDeviceSelectorVO previewDeviceSelector(ProjectDeviceSelectorQuery query);

    /**
     * 项目矩阵总览 · 设备选择面板 · 智能补选。
     * <p>基于"已选 + 目标总数"从全库可用设备中按"可用 → 不同芯片分散 → 芯片并发上限"
     * 的优先级补到 {@code fillCount} 台。返回合并后的设备 ID 集合(已选在前、补选在后、去重)。
     * <ul>
     *   <li>fillCount &lt;= |deviceIds| → 直接返回已选去重,补选为空</li>
     *   <li>候选充足 → deviceIds 长度 = fillCount</li>
     *   <li>候选不足 → deviceIds 长度 &lt; fillCount(全库已无更多可用设备)</li>
     * </ul>
     * <p>"可用"判定与 {@code previewDeviceSelector} 一致:deployed=true / ONLINE / 未锁 /
     * 已配置且开启代理。并发上限 = {@code mobile_arm_node.image_num}。
     *
     * @param query 补选请求:deviceIds(已选)+ fillCount(目标总数)
     * @return 合并后的设备 ID 集合(已选在前 + 补选在后 + 去重)
     */
    ProjectDeviceFillVO fillDevices(ProjectDeviceFillQuery query);
}