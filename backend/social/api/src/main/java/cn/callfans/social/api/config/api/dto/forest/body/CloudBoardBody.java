package cn.callfans.social.api.config.api.dto.forest.body;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 更新Board数据映射
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class CloudBoardBody {


    private String name;
    /**
     * ADB/Appium Server 运行所在 RK3588 宿主 IP
     */
    @JsonProperty("host_ip")
    private String hostIp;
    /**
     * 本板 ADB Server 端口（如 5037、5038…）
     */
    @JsonProperty("adb_port")
    private Integer adbPort;
    /**
     * 本板 Appium Server 端口（如 24701、24702…）
     */
    @JsonProperty("appium_port")
    private Integer appiumPort;
    /**
     * 本板最大挂载虚拟手机数，默认 10
     */
    @JsonProperty("max_phones")
    private Integer maxPhones;
    /**
     * 是否启用，默认 true
     */
    @JsonProperty("is_active")
    private Boolean isActive;

    /**
     * 板卡所属服务器的芯片类型（ARM_3588 / ARM_3399 / CLOUD_PHONE 等），
     * RPA 侧落库到手机表的 chip_code 字段
     */
    @JsonProperty("chip_code")
    private String chipCode;

    /**
     * 设备列表
     */
    private List<String> phones;
}
