package cn.callfans.social.api.config.api.vo.datacenter;

import lombok.Data;

/**
 * 社群聚合结果(per account_id)
 * <p>
 * 替代原 selectAccountDataPage SQL 中 ipoa_agg 派生表。
 * 业务:统计 acc_id 下的不同 group_name 数量(社群数)。
 * </p>
 *
 * @author lay
 */
@Data
public class GroupCountVO {

    /**
     * 账号 ID
     */
    private String accountId;

    /**
     * 社群数
     */
    private Integer groupNum;
}
