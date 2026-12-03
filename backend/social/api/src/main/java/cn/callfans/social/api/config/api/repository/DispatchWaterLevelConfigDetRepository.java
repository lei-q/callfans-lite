package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.entities.DispatchWaterLevelConfigDet;

/**
 * 水位配置明细子表仓库 —— {@link DispatchWaterLevelConfigDet} 的 CRUD。
 * <p>
 * append-only 语义：每条水位配置生效或水位快照产生时插入新行，从不 update / delete。
 * 读路径通常按 {@code (config_id, record_time DESC)} 或 {@code (project_id, record_time DESC)} 取最新。
 *
 * @author lay
 */
public interface DispatchWaterLevelConfigDetRepository extends BaseRepository<DispatchWaterLevelConfigDet> {
}