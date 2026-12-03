package cn.callfans.social.api.config.api.vo;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.ApplicationScript;
import lombok.*;

/**
 * @描述：创建应用话术信息返回
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月31日 15:03
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class ScriptCreateVo extends BaseDTO<ApplicationScript> {

    /**
     * 话术资源编号
     */
    private String id;
    /**
     * 话术信息
     */
    private String content;
    /**
     * minio文件资源路径
     */
    private String fileUrl;
    /**
     * 话术类型
     */
    private String scriptType;
    /**
     * 文件名
     */
    private String fileName;

    @Override
    public ApplicationScript toEntity() {
        return super.convert2entity(this, ApplicationScript.class);
    }
}
