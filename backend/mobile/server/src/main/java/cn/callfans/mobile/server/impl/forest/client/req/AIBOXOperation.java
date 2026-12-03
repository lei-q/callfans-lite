package cn.callfans.mobile.server.impl.forest.client.req;

import cn.callfans.mobile.server.impl.forest.client.AIBoxOpType;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月09日 15:00
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class AIBOXOperation extends BaseEntity {
    /**
     * 要操作的arm
     */
    private String armIp;
    /**
     * 操作
     */
    private AIBoxOpType opType;

    /**
     * 盒子接口只认小写协议值（如 {@code reset}），不认枚举的 {@code name()}（如 {@code RESET}）。
     * <p>
     * Lombok 不会重复生成同名 getter，因此序列化时该属性是 String，各 JSON 转换器都会输出
     * {@code "opType":"reset"}，与枚举常量命名规范解耦。
     */
    public String getOpType() {
        return opType == null ? null : opType.getCode();
    }

    /**
     * 取枚举形态的操作类型，供内部 switch 判断使用。
     * <p>
     * 故意不命名为 {@code getXxx}：各 JSON 转换器只认 JavaBean getter，
     * 这样不会在报文里多出一个 {@code opTypeEnum} 字段。
     */
    public AIBoxOpType opTypeEnum() {
        return opType;
    }
    /**
     * 容器编号 (根据刷机配置而定，默认都是0-4，其余为留空备用)
     */
    private String vmSN;

    /**
     * 云手机编号（从50开始）
     */
    private String phoneSN;
    /**
     * mac 地址，需要以00开头，非00开头会修改为00开头
     */
    private String mac;

    private String imei;

    private String wifimac;

    private String serialno;
    /**
     * •
     * 状态
     * all
     * running
     * stopped
     */
    private String status;
    /**
     * 重置类型
     * DATA_ONLY：默认只清理数据
     * IMAGE_ONLY：支持只恢复镜像
     * DATA_AND_IMAGE：支持同时恢复镜像、清理数据
     */
    private String resetType;
}
