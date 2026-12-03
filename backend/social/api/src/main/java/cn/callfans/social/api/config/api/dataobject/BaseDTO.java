package cn.callfans.social.api.config.api.dataobject;

import cn.callfans.commons.core.domain.BaseDO;
import com.alibaba.fastjson.JSON;
import lombok.Getter;

import java.util.function.Supplier;

/**
 * @描述： 接口服务
 * @创建人： zhuyakang
 * @创建时间：2024年05月06日 16:15
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Getter
public abstract class BaseDTO<Entity> extends BaseDO {

    public abstract Entity toEntity();

    protected <R, DTO> R convert2entity(DTO dto, Class<R> rClass) {
        return JSON.parseObject(JSON.toJSONString(dto), rClass);
    }

    public static <R, DTO> R convert2entity(Supplier<R> supplier) {
        return supplier.get();

    }

    public static <R, ENTITY> R convert2Dto(ENTITY account, Class<R> rClass) {
        return JSON.parseObject(JSON.toJSONString(account), rClass);
    }

    public static <R, ENTITY> R convert2Dto(Supplier<R> supplier) {
        return supplier.get();
    }

    public <ENTITY> ENTITY toEntity(Supplier<ENTITY> supplier) {

        return supplier.get();
    }
}
