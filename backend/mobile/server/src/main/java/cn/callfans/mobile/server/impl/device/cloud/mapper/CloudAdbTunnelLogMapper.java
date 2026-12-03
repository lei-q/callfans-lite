package cn.callfans.mobile.server.impl.device.cloud.mapper;

import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.entities.CloudAdbTunnelLog;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 云机 ADB 隧道建立记录 Mapper。
 *
 * @author everyBody
 * @since 2026-11-03
 */
@Mapper
@DS(DB.CS)
public interface CloudAdbTunnelLogMapper extends BaseMapper<CloudAdbTunnelLog> {
}
