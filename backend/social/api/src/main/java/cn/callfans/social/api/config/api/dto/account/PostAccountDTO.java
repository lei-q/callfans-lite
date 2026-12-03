package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.Account;
import com.alibaba.fastjson.JSON;
import lombok.Getter;
import lombok.Setter;

/**
 * 发帖账号
 *
 * @author zhuyk
 * @since 2024-05-06
 */
@Getter
@Setter
public class PostAccountDTO extends BaseDTO<Account> {

    private static final long serialVersionUID = 1L;

    /**
     * 账号主键
     */
    private Long id;

    /**
     * 账号
     */
    private String appAccount;


    @Override
    public Account toEntity() {
        return JSON.parseObject(JSON.toJSONString(this), Account.class);
    }

    @Override
    public String toString() {
        return super.toString();
    }
}
