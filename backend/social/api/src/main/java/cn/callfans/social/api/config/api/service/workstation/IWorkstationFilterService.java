package cn.callfans.social.api.config.api.service.workstation;

import cn.callfans.social.api.config.api.dto.workstation.AppOptionVO;
import cn.callfans.social.api.config.api.dto.workstation.NetworkOptionVO;
import cn.callfans.social.api.config.api.dto.workstation.ViewPresetVO;
import cn.callfans.social.api.config.api.req.OverviewQueryDTO;

import java.util.List;

/**
 * 筛选字典服务。
 *
 * @author lja
 * @since 2026-08-27
 */
public interface IWorkstationFilterService {

    /**
     * 列出网络地区。
     */
    List<NetworkOptionVO> listNetworks(String keyword);

    /**
     * 追加保存当前用户的一条矩阵总览筛选视图(筛选预设),并返回新视图的 id 与最终落库的 name。
     * <p>Redis key 按用户分 — {@code matrix:view:preset:{userId}},
     * 该用户每次保存时 SET 一次自己的 list,新视图追加到列表尾部,
     * 不覆盖已有数据(其它用户互不影响)。
     * <ul>
     *   <li>每次保存由后端生成 {@code UUID} 作为视图唯一 id,用于后续精确删除</li>
     *   <li>{@code view.name} 非空时原样落库;为空时按 {@code "default"} 兜底</li>
     *   <li>{@code view.query} 为空时按默认 {@link OverviewQueryDTO} 处理</li>
     * </ul>
     *
     * @param userId 当前登录用户 id
     * @param view   待保存的视图(name + 筛选条件)
     * @return Map,key 为 {@code id} / {@code name},value 为对应字符串;
     *         业务筛选项全空导致未实际写入 Redis 时返回 null
     */
    java.util.Map<String, String> saveViewPreset(Long userId, ViewPresetVO view);

    /**
     * 查询当前用户已保存的所有矩阵总览筛选视图(筛选预设)。
     *
     * @param userId 当前登录用户 id
     * @return 该用户的视图列表;未保存过时返回空列表
     */
    List<ViewPresetVO> listViewPresets(Long userId);

    /**
     * 按视图唯一 id 删除当前用户的一条视图(精确删一条)。
     *
     * @param userId 当前登录用户 id
     * @param id     视图唯一 id(UUID 字符串)
     * @return 实际删除的记录条数(0 或 1)
     */
    int deleteViewPreset(Long userId, String id);
}