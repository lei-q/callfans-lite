package cn.callfans.social.api.config.api.dataobject;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.baomidou.mybatisplus.extension.plugins.pagination.PageDTO;
import lombok.Data;

import java.util.function.Supplier;

/**
 * @描述： 接口服务
 * @author lay
 * @创建时间：2024年05月06日 16:15
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
public abstract class Page<Entity> extends PageDTO<Entity> {

    private static final long serialVersionUID = 1L;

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

    @Override
    public String toString() {
        return JSON.toJSONString(this, new SerializerFeature[]{SerializerFeature.WriteMapNullValue,
                SerializerFeature.WriteNullListAsEmpty,
                SerializerFeature.WriteNullStringAsEmpty,
                SerializerFeature.WriteNullNumberAsZero,
                SerializerFeature.WriteNullBooleanAsFalse,
                SerializerFeature.UseISO8601DateFormat});
    }
}
