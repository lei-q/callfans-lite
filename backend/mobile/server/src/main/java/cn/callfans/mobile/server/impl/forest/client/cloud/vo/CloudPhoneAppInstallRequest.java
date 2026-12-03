package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 应用安装（按文件记录）请求（OpenAPI schema: PhoneAppInstallRequest）。
 * <p>
 * 安装当前租户已启用的应用文件，安装源为租户文件记录 fileTid。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneAppInstallRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复，最多 100 个
     */
    private List<String> phoneCodes;

    /**
     * 当前租户的文件记录 ID（fs_tenant_file.id），十进制字符串
     */
    private String fileTid;
}
