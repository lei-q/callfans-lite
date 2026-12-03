package cn.callfans.social.api.config.api.dto.datacenter;

import lombok.Data;

import java.util.List;

@Data
public class DeleteDataDTO {
    /**
     * id集合(账号页传递账号id，热帖页和详情页传递id)
     */
    private List<String> ids;
}
