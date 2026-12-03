package cn.callfans.social.api.config.api.service.network;

import cn.callfans.social.api.config.api.dto.network.*;
import cn.callfans.social.api.config.api.vo.network.*;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Optional;

public interface NetworkService {
    /**
     * 分页查询网络配置
     *
     * @param dto 查询参数
     * @return 结果
     */
    Page<MobileNetworkVO> findPage(MobileNetworkPageDTO dto);

    /**
     * 导出模板
     *
     * @param response 响应
     */
    void downloadTemp(HttpServletResponse response);

    /**
     * 下载
     *
     * @param response
     * @param dto
     */
    void download(HttpServletResponse response, MobileNetworkDownloadDTO dto);

    /**
     * 导入CSV
     *
     * @param file 文件
     */
    String importCsv(MultipartFile file);

    /**
     * 保存网络配置
     *
     * @param dto 参数
     */
    void saveNetwork(MobileNetworkSaveDTO dto);

    /**
     * 删除网络配置
     *
     * @param dto 参数
     */
    void deleteNetwork(MobileNetworkDelDTO dto);

    /**
     * 根据id查询网络配置
     *
     * @param id 参数
     */
    MobileNetworkVO selectNetworkById(String id);

    /**
     * 修改网络配置
     *
     * @param dto 参数
     */
    void updateNetwork(MobileNetworkUpdateDTO dto);

    /**
     * 续费网络配置
     *
     * @param dto 参数
     */
    void renewNetwork(MobileNetworkRenewDTO dto);

    /**
     * 查询网络协议
     *
     * @return 结果
     */
    List<String> selectNetworkAgreement();

    /**
     * 绑定网络
     *
     * @param dto 参数
     */
    void bindNetwork(MobileNetworkBindDTO dto);

    /**
     * 解绑网络
     *
     * @param dto 参数
     */
    void unbindNetwork(MobileNetworkUnbindDTO dto);

    /**
     * 查询节点
     *
     * @return 结果
     */
    Page<MobileNetworkNodeVO> selectNodes(MobileNetworkNodeDTO dto);

    /**
     * 更新代理配置
     *
     * @param dto 网络ID
     */
    void updateProxy(MobileNetworkProxyDTO dto);

    /**
     * 停用代理服务
     *
     * @param dto 网络ID
     */
    void disableProxy(MobileNetworkProxyDTO dto);

    /**
     * 添加备注
     * @param dto 添加备注参数
     */
    void addRemark(MobileNetworkRemarkDTO dto);

    /**
     *  查询代理服务绑定的设备数量
     * @param id 代理服务ID
     * @return 结果
     */
    Long selectProxyBindDeviceNum(String id);

    /**
     * 查询代理服务数量和被使用的代理服务数量
     * @return 结果
     */
    ProxyNumVO selectProxyNum();

    /**
     * 查询代理服务绑定的账号
     * @return 结果
     */
    BindIdsByProxyVO selectProxyBindAccount(ProxyBindDTO dto);

    /**
     * 查询设备绑定的账号
     * @param dto 设备ID
     * @return 结果
     */
    BindIdsByDeviceVO selectDeviceBindAccount(DeviceBindDTO dto);

    /**
     * 拆分代理服务链接
     * @param networkLinkDTO 代理服务链接
     * @return 结果
     */
    ProxySplitLinkVO splitLink(NetworkLinkDTO networkLinkDTO);

    /**
     *  查询代理服务绑定的代理服务
     * @param dto 代理服务ID
     * @return 结果
     */
    ProxyBindByDeviceVO selectProxyBindProxyByDevice(ProxyBindByDeviceDTO dto);

    /**
     * 查询代理服务绑定的设备
     * @return 结果
     */
    ProxyBindDeviceVO selectProxyBindDeviceList();

    /**
     * 查询代理服务绑定的账号的异常数量
     * @return 结果
     */
    String selectProxyBindAccountRiskNum();

    /**
     * 删除代理服务绑定的数据
     * @param deviceId 删除参数
     */
    void deleteBindData(String deviceId);

    /**
     * 批量解绑代理服务
     * @param dto 解绑参数
     */
    void batchUnbindProxy(BatchUnbindProxyDTO dto);

    /**
     * 测试网络连接是否可用
     * @param dto 网络ID列表
     * @return 测试结果
     */
    List<MobileNetworkTestVO> testNetwork(MobileNetworkTestDTO dto);

    /**
     * 测试代理连接是否畅通（基于已解析的代理信息 SOCKS5 + curl ipinfo.io）。
     *
     * @param proxyInfo 拆分后的代理信息
     * @return true 代理可达
     */
    boolean testProxyConnection(ProxySplitLinkVO proxyInfo);

    /**
     * 读取代理连通性检测缓存（由代理检测定时任务或手动测速写入 Redis）。
     *
     * @param networkId 代理 ID
     * @return true=可用；false=不可用；null=尚无检测结果
     */
    Boolean getCachedAvailable(Long networkId);

    /**
     * 解析指定设备已绑定的代理信息：deviceId → MobileNetworkAssociation → MobileNetwork → splitLink。
     * 设备未绑定代理、或绑定的网络链接无法解析时返回 Optional.empty()。
     *
     * @param deviceId 设备ID（对应 MobileNetworkAssociation.phoneId）
     * @return 拆分后的代理信息
     */
    Optional<ProxySplitLinkVO> resolveDeviceProxy(String deviceId);

    /**
     * 批量解析多个设备已绑定的代理信息：
     * <ol>
     *     <li>1 次 IN 查询取所有 deviceId 对应的 MobileNetworkAssociation</li>
     *     <li>1 次 IN 查询取所有 networkId 对应的 MobileNetwork（仅 operationStatus=true）</li>
     *     <li>逐 deviceId 调 splitLink 拆出 ProxySplitLinkVO</li>
     * </ol>
     * <p>
     * 用于"健康检查"等 N 台设备并发的场景，把 2N 次同步 DB 查询降到 2 次。
     * <p>
     * 同一 networkId 绑定的多台设备在返回 Map 中都映射到同一个 ProxySplitLinkVO 实例，
     * 调用方若要做"按代理去重后探测"无需自行去重。
     *
     * @param deviceIds 设备 ID 列表（已做 null/blank 过滤；可重复）
     * @return deviceId → 拆分后的代理信息；未绑定或网络未启用代理的设备不出现在结果中
     */
    java.util.Map<String, ProxySplitLinkVO> batchResolveDeviceProxy(List<String> deviceIds);

    /**
     * 测试设备的 adb 是否可达。通过 adb connect 命令探测，并解析输出确认 "connected to" /
     * "already connected"。任何异常或超时均视为不可达（返回 false）。
     *
     * @param deviceIp 设备宿主机 IP（不含端口）
     * @return true adb 可达
     */
    boolean isAdbConnected(String deviceIp);

    /**
     * 尝试补发待办代理配置。
     * <p>
     * 查询 Redis pending 记录，存在则下发，成功后删除记录。
     * 供设备开机事件与健康过滤懒检查调用。
     *
     * @param phoneId 设备 ID
     * @return true 表示无待办或补发成功；false 表示有待办但补发失败（设备服务未就绪等）
     */
    boolean tryProvisionPendingProxy(String phoneId);

    /**
     * 尝试补停待办代理停用。
     * <p>
     * 查询 Redis pending disable 记录，存在则停用设备上的代理，成功后删除记录。
     * 供设备开机事件调用，与 tryProvisionPendingProxy 对称。
     *
     * @param phoneId 设备 ID
     * @return true 表示无待办或补停成功；false 表示有待办但补停失败（设备服务未就绪等）
     */
    boolean tryDisablePendingProxy(String phoneId);
}
