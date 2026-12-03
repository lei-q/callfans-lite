package cn.callfans.social.api.config.api.entities;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 小红书用户信息实体
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_s_xhs_user_info_ocr")
public class DataCenterUserInfo {
    /**
     *  id
     */
    private String id;

    /**
     * 昵称
     */
    private String nickname;

    /**
     * 设备ip
     */
    private String deviceIp;

    /**
     * 账号id
     */
    private String accountId;

    /**
     * 应用id
     */
    private String sourceType;

    /**
     * 小红书主页链接
     */
    private String url;

    /**
     * 关注数
     */
    private Integer follows;

    /**
     * 粉丝数
     */
    private Integer fans;

    /**
     * 获赞与收藏
     */
    private Integer interaction;

    /**
     * 采集时间
     */
    private LocalDateTime collectionTime;

}
