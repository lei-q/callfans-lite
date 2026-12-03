package cn.callfans.social.api.config.server.utils;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;

import java.util.Collection;
import java.util.Objects;

/**
 * 素材数量统计工具。
 * <p>
 * 发帖类任务的表单里有一个隐藏字段 {@code images_nums}（素材数量/图片数量），
 * 下发给 RPA 的实际取值是「本次要发的素材条数」，而不是表单里填的默认值。
 * 正常派发路径（createRunJobBody）与手动执行/重跑路径（processTask）共用这里的口径，
 * 保证两条路径下发给 RPA 的 images_nums 一致。
 *
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Slf4j
public final class MaterialCountUtils {

    private MaterialCountUtils() {
    }

    /**
     * 统计素材（表单 file 字段）条数。
     * <p>
     * 兼容 file 的多种存储形态：
     * <ul>
     *     <li>Collection / JSON 数组对象（如 [{fileUrl, fileName}]）</li>
     *     <li>JSON 数组字符串（如 "[{...}]"）</li>
     * </ul>
     *
     * @param fileValue 素材原始值
     * @return 素材条数；入参为空或无法解析时返回 null，调用方回退到表单里的旧值
     */
    public static Integer countMaterials(Object fileValue) {
        if (Objects.isNull(fileValue)) {
            return null;
        }
        try {
            if (fileValue instanceof CharSequence) {
                JSONArray array = JSONUtil.parseArray(fileValue.toString());
                return Objects.isNull(array) ? null : array.size();
            }
            if (fileValue instanceof Collection) {
                return ((Collection<?>) fileValue).size();
            }
            JSONArray array = JSONUtil.parseArray(JSONUtil.toJsonStr(fileValue));
            return Objects.isNull(array) ? null : array.size();
        } catch (Exception e) {
            log.warn("解析素材数量失败, file={}", fileValue, e);
            return null;
        }
    }
}
