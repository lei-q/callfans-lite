package cn.callfans.commons.core.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * @author lay
 */
@Getter
@Setter
public class BaseProfile extends BaseDO {
    private static final long serialVersionUID = 1L;
    /**
     * 创建者
     */
    @TableField(fill = FieldFill.INSERT)
    protected String creatorId;
    /**
     * 创建时间
     */
    @OrderBy
    @TableField(fill = FieldFill.INSERT)
    protected LocalDateTime createTime;
    /**
     * 更新者
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    protected String updatorId;
    /**
     * 更新时间
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    protected LocalDateTime updateTime;
    /**
     * 删除标识，0未删 1已删
     */
    @TableLogic
    protected Boolean deleted;

    /**
     * 版本
     */
    @Version
    protected Integer version;

    @TableField(fill = FieldFill.INSERT)
    protected Long deptId;


    @TableField(exist = false)
    protected Map<String, String> params;


//    public static <R, DTO> R convert2entity(DTO dto, Class<R> rClass) {
//        return JSON.parseObject(JSON.toJSONString(dto), rClass);
//    }
//
//    public static <R, DTO> R convert2entity(Supplier<R> supplier) {
//        return supplier.get();
//
//    }
//
//    public static <R, ENTITY> R convert2Dto(ENTITY account, Class<R> rClass) {
//        return JSON.parseObject(JSON.toJSONString(account), rClass);
//    }
//
//    public static <R, ENTITY> R convert2Dto(Supplier<R> supplier) {
//        return supplier.get();
//    }
}
