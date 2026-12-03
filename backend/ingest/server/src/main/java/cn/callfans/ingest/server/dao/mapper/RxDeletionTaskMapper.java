package cn.callfans.ingest.server.dao.mapper;

import cn.callfans.ingest.server.dao.entity.RxDeletionTaskDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * TTL 删除任务 Mapper
 */
@Mapper
public interface RxDeletionTaskMapper extends BaseMapper<RxDeletionTaskDO> {

    /**
     * 取待执行的删除任务（按创建时间升序）
     */
    @Select("SELECT * FROM rx_deletion_task WHERE task_status = 'PENDING' ORDER BY created_at ASC LIMIT #{limit}")
    List<RxDeletionTaskDO> findPending(@Param("limit") int limit);
}
