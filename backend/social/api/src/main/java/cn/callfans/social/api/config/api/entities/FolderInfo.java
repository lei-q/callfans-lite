package cn.callfans.social.api.config.api.entities;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_material_library_folder_org")
public class FolderInfo {
    /**
     * 素材文件夹id
     */
    private String id;

    /**
     * 素材文件夹名称
     */
    private String name;
}
