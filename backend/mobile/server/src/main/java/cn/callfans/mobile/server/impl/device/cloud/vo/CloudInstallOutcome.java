package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 云机应用安装结果（单台云机）。
 * <p>
 * 云 IaaS 开放平台的应用安装是异步任务，同一批云机里有的被受理、有的被拒绝、
 * 有的任务执行成功、有的执行失败，这里按云机编号给出最终结果。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudInstallOutcome {

    /**
     * 是否安装成功
     */
    private boolean success;

    /**
     * 结果说明：成功时为「安装成功」，失败时为失败原因
     */
    private String message;

    /**
     * 安装成功。
     *
     * @return 成功结果
     */
    public static CloudInstallOutcome success() {
        return CloudInstallOutcome.builder().success(true).message("安装成功").build();
    }

    /**
     * 安装失败。
     *
     * @param message 失败原因
     * @return 失败结果
     */
    public static CloudInstallOutcome fail(String message) {
        return CloudInstallOutcome.builder().success(false).message(message).build();
    }
}
