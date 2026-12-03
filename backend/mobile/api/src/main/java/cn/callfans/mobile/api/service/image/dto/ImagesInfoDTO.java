package cn.callfans.mobile.api.service.image.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class ImagesInfoDTO extends BaseEntity {

    private String digest;

    private String imgName;

    private String imgVersion;
}
