package cn.callfans.social.api.config.api.dto.script;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.ApplicationScript;
import jakarta.validation.constraints.NotEmpty;
import lombok.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * @描述：创建应用话术信息入参
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月31日 15:03
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class ScriptCreateDTO extends BaseDTO<ApplicationScript> {

    /**
     * 文件资源
     */
    @NotEmpty
    private MultipartFile file;
    /**
     * 应用类型（FACEBOOk\X\TIkTOK....）
     */
    private String appType;

    @Override
    public ApplicationScript toEntity() {
        return super.convert2entity(this, ApplicationScript.class);
    }
}
