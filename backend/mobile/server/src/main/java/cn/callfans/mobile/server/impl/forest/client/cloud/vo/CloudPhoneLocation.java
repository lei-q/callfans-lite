package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 云机 GPS 位置（OpenAPI schema: PhoneLocation）。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneLocation {

    /**
     * 纬度，范围 -90 ~ 90
     */
    private Double latitude;

    /**
     * 经度，范围 -180 ~ 180
     */
    private Double longitude;

    /**
     * 海拔，单位米；省略时平台保留原值
     */
    private Double altitudeMeters;
}
