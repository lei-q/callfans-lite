package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 删除云机内文件请求（OpenAPI schema: PhoneFileDeleteRequest）。
 * <p>
 * 每台云机创建一个删除任务，删除 {@code destinations} 指定的共享存储普通文件并核验不存在；
 * 只删普通文件，目录与符号链接会被拒绝，文件不存在视为已删除。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneFileDeleteRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复，最多 100 个
     */
    private List<String> phoneCodes;

    /**
     * 云机共享存储下的完整文件路径，最多 512 个 UTF-8 字节，最多 100 个且互不重复
     */
    private List<String> destinations;
}
