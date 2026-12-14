package cn.callfans.mobile.server.impl.notice.mapper;

import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * N5 容量扫描：按芯片节点聚合设备数/在线数。
 */
@Mapper
@DS(DB.CS)
public interface NoticeCapacityMapper {

    @Select("""
            SELECT arm_id AS armId,
                   node_id AS nodeId,
                   COUNT(*) AS total,
                   SUM(CASE WHEN device_status = '1' THEN 1 ELSE 0 END) AS online
            FROM mobile_device
            WHERE deleted = 0
            GROUP BY arm_id, node_id
            HAVING COUNT(*) >= 50
                OR SUM(CASE WHEN device_status = '1' THEN 1 ELSE 0 END) >= 5
            """)
    List<Map<String, Object>> selectCapacityWarnings();
}