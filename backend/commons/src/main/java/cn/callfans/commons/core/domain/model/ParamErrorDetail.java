package cn.callfans.commons.core.domain.model;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ParamErrorDetail extends BaseEntity {
    private static final long serialVersionUID = -2025907402303107233L;

    private String paramName;

    private String errorMsg;

}
