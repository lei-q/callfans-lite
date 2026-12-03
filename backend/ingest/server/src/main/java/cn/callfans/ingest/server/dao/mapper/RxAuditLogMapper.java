package cn.callfans.ingest.server.dao.mapper;

import cn.callfans.ingest.server.dao.entity.RxAuditLogDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 审计日志 Mapper — 简单 INSERT，无需额外查询逻辑（日志写入）
 */
@Mapper
public interface RxAuditLogMapper extends BaseMapper<RxAuditLogDO> {
}
