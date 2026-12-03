package cn.callfans.social.api.config.api.dto.account;

import lombok.Data;

import java.util.List;

@Data
public class AccountCheckDTO {
    /**
     * 设备校验信息
     */
    private List<DeviceEnableDTO> deviceEnables;
}
