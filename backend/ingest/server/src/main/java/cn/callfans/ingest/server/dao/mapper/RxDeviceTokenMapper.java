package cn.callfans.ingest.server.dao.mapper;

import cn.callfans.ingest.server.dao.entity.RxDeviceTokenDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 设备 Token 表 Mapper
 */
@Mapper
public interface RxDeviceTokenMapper extends BaseMapper<RxDeviceTokenDO> {

    /**
     * 禁用设备时批量撤销所有 token
     */
    @Update("UPDATE rx_device_token SET revoked = 1 WHERE device_id = #{deviceId} AND revoked = 0")
    int revokeByDevice(@Param("deviceId") String deviceId);

    /**
     * 校验 token：必须属于该设备、未撤销且未过期
     */
    @Select("SELECT * FROM rx_device_token WHERE token_id = #{tokenId} AND device_id = #{deviceId} "
            + "AND revoked = 0 AND expires_at > #{now} LIMIT 1")
    RxDeviceTokenDO selectValid(@Param("deviceId") String deviceId,
                                @Param("tokenId") String tokenId,
                                @Param("now") LocalDateTime now);
}
