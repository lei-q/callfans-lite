package cn.callfans.social.api.config.api.dto.interes;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.Interested;
import lombok.Data;

/**
 * @描述：兴趣表列表查询
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月11日 11:42
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class InterestedQueryDTO extends Page<Interested> {


    @Override
    public Interested toEntity() {
        return super.convert2entity(this, Interested.class);
    }
}
