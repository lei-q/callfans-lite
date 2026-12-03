package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import jakarta.validation.constraints.Size;

/**
 * 素材库文件夹实体
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_material_folder")
@Builder
public class MaterialFolder extends BaseProfile {
    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 文件夹名称
     */
    @Size(max = 10, message = "文件夹名称不能超过10个字符")
    private String folderName;

    /**
     * 父级文件夹id
     */
    private Long parentId;

    /**
     * 文件夹数量
     */
    private Integer folderNum;

    /**
     * 文件夹大小
     */
    private Integer folderSize;

    /**
     * 文件夹文件数量
     */
    private Integer folderFileNum;

    /**
     * 排序字段
     */
    private Integer sortIndex;
}
