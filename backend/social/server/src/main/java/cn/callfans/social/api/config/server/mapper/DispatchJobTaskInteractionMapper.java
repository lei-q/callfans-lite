package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.entities.DispatchJobTaskInteraction;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * DispatchJobTaskInteraction Mapper。
 * <p>
 * 纯 {@link BaseMapper} —— 不写任何 {@code @Insert/@Update/@Select} 注解，
 * 累加语义在 {@code DispatchJobTaskInteractionServiceImpl} 中通过 MP 的
 * {@code IService} API（{@code this.getOne / this.save / this.update}）实现。
 * <p>
 * 这样做的原因：
 * <ul>
 *     <li>原 ON DUPLICATE KEY UPDATE 原子 SQL 与 DDL（{@code creator_id/updator_id} 缺失）
 *         不匹配 → MySQL 抛 {@code Unknown column}，被 Service 静默吞掉 → 表现为
 *         "cache 有数据但 DB 没落库"</li>
 *     <li>改用纯 MP API 后,INSERT 时显式预填 {@code BaseProfile} 全字段,
 *         避开 {@code MyMetaObjectHandler} 在 {@code @Async} 线程下
 *         {@code strictInsertFill} 静默失败导致 {@code dept_id/create_time} 缺失的问题</li>
 *     <li>UPDATE 走 {@code this.update(LambdaUpdateWrapper)} 而非 {@code updateById},
 *         主动绕开 {@code @Version} 乐观锁 —— 单 job_task_id 的 SUCCESS 回调天然单线程,
 *         无需乐观锁兜底</li>
 * </ul>
 *
 * @author lay
 * @date 2026-08-19
 */
public interface DispatchJobTaskInteractionMapper extends BaseMapper<DispatchJobTaskInteraction> {
}
