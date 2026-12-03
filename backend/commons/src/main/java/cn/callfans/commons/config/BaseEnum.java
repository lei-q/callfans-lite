package cn.callfans.commons.config;

import com.baomidou.mybatisplus.annotation.IEnum;

import java.io.Serializable;

/**
 * 枚举定义时全部都要大写
 *
 * <pre>
 *     举例：
 *          {@link cn.callfans.commons.enums.AdbDeviceEnum}这是个自定义枚举 登录状态
 *          内部有四个选项，分别是LOGINED、NOT_LOGIN、LOGIN_FAILE、BE_LOGIN，落库时，数据和枚举名称一致
 *          如果一个账号是已登录状态，此时数据库中存储的则是LOGINED，前端页面展示为已登录
 *          在下拉选择框中如下
 *          - 登录状态
 *              - 已登录
 *              - 未登录
 *              - 登录失败
 *              - 登录中
 *
 * </pre>
 *
 *
 * @author lay
 */
public interface BaseEnum<T extends Serializable> extends IEnum<T> {
    /**
     * 枚举中文含义（用于前端展示）
     * @return
     */
    String getContent();

    /**
     * 枚举英文含义（和数据库存储一致）
     * @return
     */
    String getName();

    /**
     * 枚举组名
     * @return
     */
    String group();

    /**
     * 枚举组的中文含义（用于前端展示）
     * @return
     */
    String getGroupContent();

    default Integer getLevel(){
        return 0;
    }

    default String getMark(){
        return "default";
    }
}
