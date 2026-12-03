package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.entities.DispatchWaterLevelConfig;

/**
 * 水位配置主表仓库 —— {@link DispatchWaterLevelConfig} 的 CRUD。
 * <p>
 * 业务约定：{@code project_id} 上有 UNIQUE 约束，所以业务上一项目仅一行配置。
 * 读路径通常按 {@code project_id} 等值 + {@code .last("LIMIT 1")} 即可拿到唯一一行。
 *
 * @author lay
 */
public interface DispatchWaterLevelConfigRepository extends BaseRepository<DispatchWaterLevelConfig> {
}