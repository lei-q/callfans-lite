package cn.callfans.social.api.config.api.dto.suite;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 * @描述：删除分组
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月15日 10:32
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class SuiteDelDTO extends BaseDTO<MobileSuite> {

    /**
     * 分组编号集合
     */
    @NotEmpty(message = "分组集合不可为空")
    private List<String> suiteIds;

    @Override
    public MobileSuite toEntity() {
        return super.convert2entity(this, MobileSuite.class);
    }
}
