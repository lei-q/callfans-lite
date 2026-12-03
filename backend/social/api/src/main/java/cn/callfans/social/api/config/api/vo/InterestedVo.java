package cn.callfans.social.api.config.api.vo;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.Interested;
import lombok.Data;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月11日 11:51
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class InterestedVo extends BaseDTO<Interested> {

    /**
     * 主键
     */
    private String id;

    /**
     * 兴趣名称
     */
    private String interestedName;

    @Override
    public Interested toEntity() {
        return super.convert2entity(this, Interested.class);
    }
}
