package cn.callfans.social.api.config.api.dto.datacenter;

import lombok.Data;

import java.util.List;

@Data
public class AccountsDataExportDTO {
    /**
     * 应用id
     */
    private String appId;

    /**
     * 账号id集合
     */
    private List<String> accountIds;
}
