package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.vo.schedule.ScheduleAccDbVo;
import cn.callfans.social.api.config.api.entities.SystemTaskSchedule;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.toolkit.Db;
import org.apache.ibatis.annotations.Param;

import java.util.Date;
import java.util.List;

/**
 * <p>
 * 计划日程表 Mapper 接口
 * </p>
 *
 * @author zhuyakang_enginee
 * @since 2024-12-02
 */
public interface SystemTaskScheduleMapper extends BaseMapper<SystemTaskSchedule> {

    List<ScheduleAccDbVo> listSchedule(List<String> accountIds, List<Long> planIds,
                                       @Param("startTime") Date startTime, @Param("endTime") Date endTime);

        default boolean insertOrUpdateBatch(List<SystemTaskSchedule> entities) {
        // 特殊：SQL Server 批量插入后，获取 id 会报错，因此通过循环处理
        return Db.saveOrUpdateBatch(entities);
    }

    List<ScheduleAccDbVo> selectDeviceJobByIds(List<String> deviceIds, @Param("startTime") Date startTime, @Param("endTime") Date endTime);
}
