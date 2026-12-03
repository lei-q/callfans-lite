package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 云机应用卸载结果（单台云机）。
 * <p>
 * 云 IaaS 开放平台的应用卸载是异步任务，同一批云机里有的被受理、有的被拒绝、
 * 有的任务执行成功、有的执行失败，这里按云机编号给出最终结果。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudUninstallOutcome {

    /**
     * 是否卸载成功
     */
    private boolean success;

    /**
     * 结果说明：成功时为「卸载成功」，失败时为失败原因
     */
    private String message;

    /**
     * 卸载成功。
     *
     * @return 成功结果
     */
    public static CloudUninstallOutcome success() {
        return CloudUninstallOutcome.builder().success(true).message("卸载成功").build();
    }

    /**
     * 卸载成功，但应用本来就没装（平台幂等返回 {@code removed=false}）。
     *
     * @param message 结果说明
     * @return 成功结果
     */
    public static CloudUninstallOutcome success(String message) {
        return CloudUninstallOutcome.builder().success(true).message(message).build();
    }

    /**
     * 卸载失败。
     *
     * @param message 失败原因
     * @return 失败结果
     */
    public static CloudUninstallOutcome fail(String message) {
        return CloudUninstallOutcome.builder().success(false).message(message).build();
    }
}
