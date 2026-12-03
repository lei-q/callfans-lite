package cn.callfans.social.api.config.api.dto.datacenter;

import lombok.Data;

import java.util.List;

@Data
public class AccountsHosPostExportDTO {
    /**
     * 应用id
     */
    private String appId;

    /**
     * id集合
     */
    private List<String> ids;

}
