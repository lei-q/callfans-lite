package cn.callfans.social.api.config.api.dto.network;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class MobileNetworkRenewDTO {
    /**
     * 主键ID
     */
    private String id;

    /**
     * 指定到期时间。
     * <p>
     * 为空时沿用历史语义：在当前到期时间上加 6 个月；非空时精确设置为该值（不叠加）。
     * 必须晚于当前时间，否则拒绝续费。
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime expirationTime;
}
