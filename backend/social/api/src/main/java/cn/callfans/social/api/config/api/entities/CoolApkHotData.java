package cn.callfans.social.api.config.api.entities;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName(value = "social_coolapk_hot_data")
public class CoolApkHotData {

    /**
     * 主键id
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 热点排名
     */
    private Integer hotRank;

    /**
     *  内容
     */
    private String content;

    /**
     * 作者昵称
     */
    private String author;

    /**
     * 采集时间
     */
    @TableField(value = "collection_time")
    private LocalDateTime updateTime;

}
