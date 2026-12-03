package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.entities.DispatchJobTaskInteraction;

/**
 * 任务维度互动指标 Repository。
 * <p>
 * 仿 {@code DispatchJobTaskRepository} / {@code DispatchCommentRecordRepository} 模式：
 * Repository 层对外暴露 {@code IService<Entity>} + {@code BaseMapper<Entity>}，
 * 供其他 Service 注入使用。
 *
 * @author lay
 * @date 2026-08-18
 */
public interface IDispatchJobTaskInteractionRepository extends BaseRepository<DispatchJobTaskInteraction> {
}