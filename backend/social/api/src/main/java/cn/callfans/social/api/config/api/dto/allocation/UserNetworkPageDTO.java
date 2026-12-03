package cn.callfans.social.api.config.api.dto.allocation;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.UserNetwork;
import lombok.Data;

@Data
public class UserNetworkPageDTO extends Page<UserNetwork> {
    /**
     * 搜索条件 所有者-所属地区-IP-链接-到期时间-代理分组-备注
     */
    private String condition;

    @Override
    public UserNetwork toEntity() {
        return super.convert2entity(this, UserNetwork.class);
    }
}
