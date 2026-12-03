package cn.callfans.social.api.config.api.dto.allocation;

import lombok.Data;

import java.util.List;

@Data
public class NetworkUserDTO {

    /**
     * 网络id集合
     */
    private List<String> networkIds;
}
