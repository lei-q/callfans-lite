package cn.callfans.mobile.server.impl.forest.client.req;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;
import lombok.experimental.Accessors;

/**
 * @描述：未来云播登录
 * @創建人： Harman/Kardon
 * @創建時間：2025年03月28日 13:46
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = false)
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class CARMLoginReq extends BaseEntity {

    /**
     * 手机号码
     */
    private String phone;
    /**
     * 密码
     */
    private String password;
}
