package cn.callfans.social.api.config.api.dto.appllication;

import com.baomidou.mybatisplus.annotation.TableField;
import lombok.Data;

import java.util.List;

@Data
public class ApplicationIdsDTO {
    /**
     * 勾选的id
     */
    @TableField(exist = false)
    private List<Long> checkIds;
}
