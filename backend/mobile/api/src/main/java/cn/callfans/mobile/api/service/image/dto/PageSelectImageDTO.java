package cn.callfans.mobile.api.service.image.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

import java.util.Date;

@Data
public class PageSelectImageDTO extends BaseEntity {

    private String imgId;

    private String imgName;

    private String imgVersion;

    private String vagueSearchResult;

    private Integer deviceNum;

    private Date createTime;
}
