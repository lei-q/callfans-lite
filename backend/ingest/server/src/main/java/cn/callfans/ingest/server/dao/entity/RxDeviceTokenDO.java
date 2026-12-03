package cn.callfans.ingest.server.dao.entity;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 设备 token 表（rx_device_token）
 * v0.2 免 token：仍签发并记录，rx.auth.token-verify-enabled=true 时启用。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("rx_device_token")
public class RxDeviceTokenDO extends BaseDO {

    /** token 唯一 ID（UUIDv4，主键） */
    @TableId(value = "token_id", type = IdType.INPUT)
    private String tokenId;

    /** 设备 ID（外键 rx_device.device_id） */
    private String deviceId;

    /** token JWT 主体（jti claim） */
    private String jwtId;

    /** token 过期时间 */
    private LocalDateTime expiresAt;

    /** token 签发时间 */
    private LocalDateTime issuedAt;

    /** 是否撤销（禁用设备时批量撤销所有 token） */
    private Boolean revoked;
}
