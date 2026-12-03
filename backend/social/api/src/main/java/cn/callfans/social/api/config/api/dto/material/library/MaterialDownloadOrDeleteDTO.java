package cn.callfans.social.api.config.api.dto.material.library;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

@Data
public class MaterialDownloadOrDeleteDTO {
    /**
     * 素材id列表
     */
    @NotEmpty(message = "素材编号不可为空")
    private List<String> ids;
}
