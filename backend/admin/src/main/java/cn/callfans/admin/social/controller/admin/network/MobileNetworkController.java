package cn.callfans.admin.social.controller.admin.network;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.dto.LeaseRouteDTO;
import cn.callfans.mobile.api.service.device.dto.LeaseRouteResultVO;
import cn.callfans.social.api.config.api.dto.network.*;
import cn.callfans.social.api.config.api.service.network.NetworkService;
import cn.callfans.social.api.config.api.vo.network.*;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;


/**
 * 网络配置前端控制器
 *
 * @author lijingao
 */
@RestController
@RequestMapping("/social/mobile-network")
public class MobileNetworkController {

    @Resource
    private NetworkService networkService;
    @Resource
    private IMobileDeviceService mobileDeviceService;

    /**
     * 分页查询网络配置
     *
     * @param dto 查询参数
     * @return 结果
     */
    @PostMapping("/page")
    public AjaxResult<Page<MobileNetworkVO>> findPage(@RequestBody MobileNetworkPageDTO dto) {
        Page<MobileNetworkVO> page = networkService.findPage(dto);
        return AjaxResult.success(page);
    }

    /**
     * 下载模板
     *
     * @param response 响应
     */
    @GetMapping("/download/temp")
    public void downloadTemp(HttpServletResponse response) {
        networkService.downloadTemp(response);
    }


    /**
     * 下载
     *
     * @param response 响应
     * @param dto 下载参数
     */
    @PostMapping("/download")
    public void download(HttpServletResponse response, @RequestBody MobileNetworkDownloadDTO dto) {
        networkService.download(response, dto);
    }

    /**
     * 网络配置
     * <p>
     * 批量操作：单台失败不中断后续设备，返回成功/失败明细。
     *
     * @param dto 入参信息
     * @return 结果（含成功/失败计数 + 失败设备明细）
     */
    @PostMapping("/dedicated-line")
    public AjaxResult<LeaseRouteResultVO> dedicatedLine(@RequestBody DedicatedLineDTO dto) {
        LeaseRouteResultVO result = mobileDeviceService.updateLeaseRoute(PropertyUtils.copy(dto, LeaseRouteDTO.class));
        return AjaxResult.success(result);
    }

    /**
     * 取消网络配置
     * <p>
     * 批量操作：单台失败不中断后续设备，返回成功/失败明细。
     *
     * @param dto 入参信息
     * @return 结果（含成功/失败计数 + 失败设备明细）
     */
    @DeleteMapping("/cancel/dedicated-line")
    public AjaxResult<LeaseRouteResultVO> cancelDedicatedLine(@RequestBody DedicatedLineDTO dto) {
        dto.setRouteIp(null);
        LeaseRouteResultVO result = mobileDeviceService.updateLeaseRoute(PropertyUtils.copy(dto, LeaseRouteDTO.class));
        return AjaxResult.success(result);
    }

    /**
     * 导入模板
     *
     * @param file 文件
     * @return 结果
     */
    @PostMapping("/import/csv")
    public AjaxResult<String> importCsv(@RequestParam("file") MultipartFile file) {
        String result = networkService.importCsv(file);
        return AjaxResult.success(null, result);
    }

    /**
     * 保存网络配置
     *
     * @param dto 参数
     * @return 结果
     */
    @PostMapping("/save")
    public AjaxResult<?> saveNetwork(@RequestBody @Valid MobileNetworkSaveDTO dto) {
        networkService.saveNetwork(dto);
        return AjaxResult.success();
    }

    /**
     * 删除网络配置
     *
     * @param dto 参数
     * @return 结果
     */
    @DeleteMapping("/delete")
    public AjaxResult<?> deleteNetwork(@RequestBody MobileNetworkDelDTO dto) {
        networkService.deleteNetwork(dto);
        return AjaxResult.success();
    }

    /**
     * 根据id查询网络配置
     *
     * @param id 参数
     * @return 结果
     */
    @GetMapping("/{id}")
    public AjaxResult<MobileNetworkVO> selectNetworkById(@PathVariable("id") String id) {
        MobileNetworkVO mobileNetworkVO = networkService.selectNetworkById(id);
        return AjaxResult.success(mobileNetworkVO);
    }

    /**
     * 修改网络配置
     *
     * @param dto 参数
     * @return 结果
     */
    @PutMapping("/update")
    public AjaxResult<?> updateNetwork(@RequestBody MobileNetworkUpdateDTO dto) {
        networkService.updateNetwork(dto);
        return AjaxResult.success();
    }

    /**
     * 续费网络配置
     *
     * @param dto 参数
     * @return 结果
     */
    @PutMapping("/renew")
    public AjaxResult<?> renewNetwork(@RequestBody MobileNetworkRenewDTO dto) {
        networkService.renewNetwork(dto);
        return AjaxResult.success();
    }

    /**
     * 获取网络协议列表
     *
     * @return 结果
     */
    @GetMapping("/agreements/list")
    public AjaxResult<List<String>> selectNetworkAgreement() {
        List<String> agreementList = networkService.selectNetworkAgreement();
        return AjaxResult.success(agreementList);
    }

    /**
     * 绑定网络
     *
     * @param dto 参数
     * @return 结果
     */
    @PutMapping("/bind")
    public AjaxResult<?> bindNetwork(@RequestBody MobileNetworkBindDTO dto) {
        networkService.bindNetwork(dto);
        return AjaxResult.success();
    }

    /**
     * 解绑网络
     *
     * @param dto 参数
     * @return 结果
     */
    @PutMapping("/unbind")
    public AjaxResult<?> unbindNetwork(@RequestBody MobileNetworkUnbindDTO dto) {
        networkService.unbindNetwork(dto);
        return AjaxResult.success();
    }

    /**
     * 查询节点列表
     *
     * @return 结果
     */
    @GetMapping("/nodes")
    public AjaxResult<Page<MobileNetworkNodeVO>> selectNodes(MobileNetworkNodeDTO dto) {
        Page<MobileNetworkNodeVO> page = networkService.selectNodes(dto);
        return AjaxResult.success(page);
    }

    /**
     * 更新代理配置
     *
     * @param dto 网络id
     * @return 结果
     */
    @PostMapping("/proxy/update")
    public AjaxResult<?> updateProxy(@RequestBody MobileNetworkProxyDTO dto) {
        networkService.updateProxy(dto);
        return AjaxResult.success();
    }

    /**
     * 停用代理服务
     *
     * @param dto 代理参数（包含网络id）
     * @return 操作结果
     */
    @PostMapping("/proxy/disable")
    public AjaxResult<?> disableProxy(@RequestBody MobileNetworkProxyDTO dto) {
        networkService.disableProxy(dto);
        return AjaxResult.success();
    }

    /**
     * 添加备注
     *
     * @param dto 添加备注参数
     * @return 结果
     */
    @PostMapping("/add-remark")
    public AjaxResult<?> addRemark(@RequestBody MobileNetworkRemarkDTO dto) {
        networkService.addRemark(dto);
        return AjaxResult.success();
    }

    /**
     * 查询代理绑定设备数量
     *
     * @param id 代理id
     * @return 结果
     */
    @GetMapping("/proxy/bind-device-num/{id}")
    public AjaxResult<Long> selectProxyBindDeviceNum(@PathVariable("id") String id) {
        return AjaxResult.success(networkService.selectProxyBindDeviceNum(id));
    }

    /**
     * 查询代理数量和被使用的代理数量
     *
     * @return 结果
     */
    @GetMapping("/proxy/num")
    public AjaxResult<ProxyNumVO> selectProxyNum() {
        ProxyNumVO proxyNumVO = networkService.selectProxyNum();
        return AjaxResult.success(null, proxyNumVO);
    }

    /**
     * 获取代理绑定的账号和设备
     *
     * @return 结果
     */
    @PostMapping("/proxy/bind-account")
    public AjaxResult<BindIdsByProxyVO> selectProxyBindAccount(@RequestBody ProxyBindDTO dto) {
        BindIdsByProxyVO vo = networkService.selectProxyBindAccount(dto);
        return AjaxResult.success(vo);
    }

    /**
     * 获取设备绑定的账号和代理
     *
     * @param dto 设备id
     * @return 结果
     */
    @PostMapping("/device/bind-account")
    public AjaxResult<BindIdsByDeviceVO> selectDeviceBindAccount(@RequestBody DeviceBindDTO dto) {
        BindIdsByDeviceVO vo = networkService.selectDeviceBindAccount(dto);
        return AjaxResult.success(vo);
    }

    /**
     * 切割代理链接获取ip和端口
     *
     * @param networkLinkDTO 代理链接
     * @return 结果
     */
    @PostMapping("/proxy/split-link")
    public AjaxResult<ProxySplitLinkVO> splitLink(@RequestBody NetworkLinkDTO networkLinkDTO) {
        ProxySplitLinkVO vo = networkService.splitLink(networkLinkDTO);
        return AjaxResult.success(vo);
    }

    /**
     * 根据设备查询绑定的代理
     *
     * @param dto 设备id
     * @return 结果
     */
    @PostMapping("/proxy/bind-proxy-by-device")
    public AjaxResult<ProxyBindByDeviceVO> selectProxyBindProxyByDevice(@RequestBody ProxyBindByDeviceDTO dto) {
        ProxyBindByDeviceVO proxyByDevice = networkService.selectProxyBindProxyByDevice(dto);
        return AjaxResult.success(proxyByDevice);
    }

    /**
     * 获取代理绑定的设备列表
     *
     * @return 代理绑定设备列表
     */
    @GetMapping("/proxy/bind-device-list")
    public AjaxResult<ProxyBindDeviceVO> selectProxyBindDeviceList() {
        ProxyBindDeviceVO proxyBindDeviceList = networkService.selectProxyBindDeviceList();
        return AjaxResult.success(null, proxyBindDeviceList);
    }

    /**
     * 查询代理绑定账号的风控数
     *
     * @return 风控账号数量
     */
    @GetMapping("/proxy/bind-account-risk-num")
    public AjaxResult<String> selectProxyBindAccountRiskNum() {
        String num = networkService.selectProxyBindAccountRiskNum();
        return AjaxResult.success(null,num);
    }

    /**
     * 物理删除网络绑定的数据
     *
     * @param dto 待删除参数（设备id）
     * @return 操作结果
     */
    @DeleteMapping("/delete-bind-data")
    public AjaxResult<?> deleteBindData(@RequestBody DelMobileNetworkDelDTO dto) {
        networkService.deleteBindData(dto.getDeviceId());
        return AjaxResult.success();
    }

    /**
     * 批量解绑代理
     *
     * @param dto 批量解绑代理参数
     * @return 操作结果
     */
    @PostMapping("/batch-unbind-proxy")
    public AjaxResult<?> batchUnbindProxy(@RequestBody BatchUnbindProxyDTO dto) {
        networkService.batchUnbindProxy(dto);
        return AjaxResult.success();
    }

    /**
     * 测试网络连接是否可用
     *
     * @param dto 测试参数
     * @return 测试结果列表
     */
    @PostMapping("/test")
    public AjaxResult<List<MobileNetworkTestVO>> testNetwork(@RequestBody MobileNetworkTestDTO dto) {
        List<MobileNetworkTestVO> result = networkService.testNetwork(dto);
        return AjaxResult.success(result);
    }
}
