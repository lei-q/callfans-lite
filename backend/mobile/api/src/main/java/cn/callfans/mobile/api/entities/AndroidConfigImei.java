package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.sql.Date;

/**
 * 安卓设备 Imei 码
 */
@Data
@TableName("mobile_android_config_imei")
public class AndroidConfigImei extends BaseDO {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    private Long id;
    /**
     * 租户
     */
    private String tenant;
    /**
     * 移动设备型号
     */
    private String tac;
    /**
     * 生产工厂代码
     */
    private String fac;
    /**
     * 序列号
     */
    private String snr;
    /**
     * 备用号码 默认为 0
     */
    private String sp;
    /**
     * imei 码状态; leisure空闲、disseizin 侵占、disposal 销毁
     */
    private String status;
    /**
     * 占用时间
     */
    private Date disseizinTime;

    /**
     * 分解 imei 码
     *
     * @param imei
     * @return
     */
    public static String[] separate(String imei) {
        Assert.isTrue(imei.length() == 15, () -> new IllegalArgumentException(StrUtil.format("imei 码长度应为 15位，当前 imei:【{}】是【{}】位，请检查数据！", imei, imei.length())));
        return new String[]{
                StrUtil.sub(imei, 0, 6),
                StrUtil.sub(imei, 6, 8),
                StrUtil.sub(imei, 8, 14),
                StrUtil.sub(imei, 14, 15)
        };
    }


    public String getImei() {
        return tac + fac + snr + sp;
    }

}
