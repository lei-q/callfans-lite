package cn.callfans.social.api.config.api.req;

import lombok.Data;

import java.util.List;

/**
 * 项目矩阵总览 · 设备选择面板查询参数。
 * <p>POST body 入参,字段:
 * <ul>
 *   <li>{@link #deviceIds} — 候选设备 ID 集合(从矩阵分页查出来的那批设备)</li>
 * </ul>
 * 智能补选逻辑独立接口处理,本接口只负责"按设备 ID 集合装配面板数据"。
 *
 * @author lja
 * @since 2026-09-04
 */
@Data
public class ProjectDeviceSelectorQuery {

    /**
     * 设备 ID 集合(从矩阵分页查出来的那批设备)。
     * <p>空集合 = 不返回设备,只返回空 chip × slot 网格。
     */
    private List<String> deviceIds;
}
