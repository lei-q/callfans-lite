package cn.callfans.social.api.config.api.vo.datacenter;

import lombok.Data;

/**
 * 账号快照行（social_s_xhs_user_info_ocr 中某账号的一行）。Lite 下取代 TDengine user_metrics。
 */
@Data
public class UserInfoSnapshotVO {
    private String accountId;
    private String nickname;
    /** 粉丝数 */
    private Long fans;
    /** 关注数 */
    private Long follows;
    /** 互动数（获赞与收藏） */
    private Long interaction;
}
