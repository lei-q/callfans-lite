package cn.callfans.social.api.config.api.dto.plan;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.Account;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import lombok.experimental.Accessors;

/**
 * @描述：分页参数
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月08日 16:03
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class PlanAccountPageDTO extends Page<Account> {

    /**
     * 计划编号
     */
    @NotNull(message = "查询计划编号不可为空")
    private String planId;
    /**
     * 所属账号/设备
     */
    private String searchValue;

    @Override
    public Account toEntity() {
        return super.convert2entity(this, Account.class);
    }
}
