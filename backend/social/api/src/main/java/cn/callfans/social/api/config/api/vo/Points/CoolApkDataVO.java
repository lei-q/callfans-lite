package cn.callfans.social.api.config.api.vo.Points;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class CoolApkDataVO {
    /**
     * 主键id
     */
    private String id;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 热点排名
     */
    private Integer hotRank;

    /**
     * 作者昵称
     */
    private String author;

    /**
     *  内容
     */
    private String content;

    /**
     * 是否锁定
     */
    private Boolean locked;
}
