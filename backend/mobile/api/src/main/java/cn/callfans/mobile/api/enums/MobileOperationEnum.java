package cn.callfans.mobile.api.enums;

import com.gy.android.exception.BusinessException;
import lombok.Getter;
import org.springframework.util.StringUtils;

@Getter
public enum MobileOperationEnum {

    SHUTDOWN        ("关机"),
    POWER_ON        ("开机"),
    RESTART         ("重启"),
    CHANGE_IMG      ("更改镜像"),
    MODIFY          ("修改设备信息"),
    GPS             ("GPS 设置"),
    ;

    private String value;

    MobileOperationEnum(String value) {
        this.value = value;
    }

    public void setValue(String value) {
        this.value = value;
    }

    public static MobileOperationEnum convert(String code) {
        if (StringUtils.isEmpty(code)) return null;
        for (MobileOperationEnum value : MobileOperationEnum.values()) {
            if (value.name().equals(code)){
                return value;
            }
        }
        throw new BusinessException("更多功能，敬请期待");
    }
}
