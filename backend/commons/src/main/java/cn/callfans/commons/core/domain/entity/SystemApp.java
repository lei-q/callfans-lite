package cn.callfans.commons.core.domain.entity;

import cn.callfans.commons.core.domain.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;


@Data
@AllArgsConstructor
@NoArgsConstructor
public class SystemApp{
    /**
     * 应用id
     */
    @TableId(value = "origin_id", type = IdType.INPUT)
    private String originId;
    /**
     * 应用名称
     */
    private String title;

}
