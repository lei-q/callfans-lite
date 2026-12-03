package cn.callfans.mobile.api.serializer;

import com.alibaba.fastjson2.writer.ObjectWriter;
import com.alibaba.fastjson2.JSONWriter;

import java.lang.reflect.Type;

/**
 * fastjson2 Long → String 序列化器。
 * <p>
 * 解决前端 JS 解析超过 2^53-1 的 Long 时精度丢失问题（如 notifyId 雪花ID）。
 * 序列化时把 Long 输出为 JSON 字符串，前端拿到原始精确值。
 * <p>
 * 用法：{@code @JSONField(serializeUsing = LongAsStringSerializer.class)}
 *
 * @author lay
 * @since 2026-09-17
 */
public class LongAsStringSerializer implements ObjectWriter {

    @Override
    public void write(JSONWriter jsonWriter, Object object, Object fieldName, Type fieldType, long features) {
        if (object == null) {
            jsonWriter.writeNull();
            return;
        }
        // 统一输出为字符串，避免 JS Number 精度丢失
        jsonWriter.writeString(object.toString());
    }
}
