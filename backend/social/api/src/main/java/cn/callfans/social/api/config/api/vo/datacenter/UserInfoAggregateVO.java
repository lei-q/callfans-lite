package cn.callfans.social.api.config.api.vo.datacenter;

import lombok.Data;

/**
 * 用户信息 OCR 聚合结果(per account_id)
 * <p>
 * 替代原 selectAccountDataPage SQL 中 ui 派生表。
 * 业务:取时间区间内最新一条 + 区间前最近一条,计算粉丝增量。
 * </p>
 *
 * @author lay
 */
@Data
public class UserInfoAggregateVO {

    /**
     * 账号 ID
     */
    private String accountId;

    /**
     * 昵称
     */
    private String nickname;

    /**
     * 最新粉丝数
     */
    private Integer latestFans;

    /**
     * 最新关注数
     */
    private Integer latestFollows;

    /**
     * 最新互动数(获赞与收藏)
     */
    private Integer latestInteraction;

    /**
     * 粉丝增量 = 区间内最新 - 区间前最近(若区间前无数据则为最新值)
     */
    private Integer fansIncrement;
}
