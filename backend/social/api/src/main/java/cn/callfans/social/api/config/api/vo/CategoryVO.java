package cn.callfans.social.api.config.api.vo;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import lombok.Data;

/**
 * @author lay
 */
@Data
public class CategoryVO extends BaseDTO {
    private String group;
    private String code;
    private String name;
    @Override
    public Object toEntity() {
        return null;
    }

}
