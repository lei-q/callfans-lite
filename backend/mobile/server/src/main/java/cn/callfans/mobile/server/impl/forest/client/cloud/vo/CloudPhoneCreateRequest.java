package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 云机创建请求（OpenAPI schema: PhoneCreateRequest）。
 * <p>
 * 按每块板卡已设置的云机类型创建；板卡未配置云机类型时拒绝该板卡。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneCreateRequest {

    /**
     * 板卡编号列表；各编号去除首尾空白后不得重复
     */
    private List<String> boardCodes;

    /**
     * 每张板卡创建的云机数量，范围 1~100
     */
    private Integer phoneCount;

    /**
     * 品牌机型编号，不得仅包含空白字符
     */
    private String phoneModelCode;

    /**
     * 目标镜像引用（镜像名称与标签）
     */
    private CloudImageRef image;

    /**
     * 创建后是否启动；省略时为 true，false 表示只创建处于关闭状态的云机
     */
    private Boolean start;
}
