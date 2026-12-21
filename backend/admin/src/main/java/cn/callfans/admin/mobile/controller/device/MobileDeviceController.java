package cn.callfans.admin.mobile.controller.device;

import cn.callfans.admin.mobile.controller.device.req.*;
import cn.callfans.admin.mobile.controller.device.resp.*;
import cn.callfans.admin.mobile.controller.device.resp.GetMobileDeviceBrandResp;
import cn.callfans.commons.constants.MobilePantJobResult;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.DeviceMessageUtils;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.DeviceOrg;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IDeviceOrgService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.dto.*;
import cn.callfans.mobile.api.service.device.param.*;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import org.springframework.beans.factory.ObjectProvider;
import cn.callfans.mobile.server.config.uitree.UiTreeNode;
import cn.callfans.mobile.server.config.uitree.XmlUtil;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.codec.Base64;
import cn.hutool.core.io.FileUtil;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.parser.Feature;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jcraft.jsch.JSchException;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.compress.utils.IOUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static cn.callfans.commons.core.domain.AjaxResult.error;
import static cn.callfans.commons.core.domain.AjaxResult.success;

/**
 * 设备前端控制器
 *
 * @author everyBody
 * @since 2023-12-23
 */
@Slf4j
@RestController
@RequestMapping("/mcc/api/device")
public class MobileDeviceController {

    private static final Pattern PHONE_NUMBER = Pattern.compile("\\+?[0-9]{6,20}");

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private IDeviceOrgService deviceOrgService;

    @Resource
    private ObjectProvider<INoticeCenterService> noticeCenterServiceProvider;

//    @Value("${mobile.websocket.default-url}")
//    private String webSocketUrl;

    @Resource
    private IArmServerService armServerService;

    /**
     * 重置设备
     *
     * @param req 重置设备请求参数
     * @return 重置结果
     */
    @PostMapping(value = {"/reset", "/reset/"})
    public AjaxResult reset(@Valid @RequestBody ResetDeviceReq req) {
        log.info("开始重置设备，设备编号集合：【{}】", JSON.toJSONString(req));
        if (mobileDeviceService.resetMobileDeviceByIds(req.getDeviceIds())) {
            log.info("重置设备成功：【{}】", req.getDeviceIds());
            return success(req.getDeviceIds());
        }
        log.error("重置失败，请检查日志信息, deviceIds={}", JSON.toJSONString(req.getDeviceIds()));
        // 具体失败原因（如云平台拒绝原因）由服务层抛业务异常透出，这里只兜底安装记录清理失败等场景
        return error(I18nUtils.getMessage("error.device.reset.failed"), req.getDeviceIds());
    }

    /**
     * 设备信息分页查询
     *
     * @param req 设备分页查询请求参数
     * @param result 绑定校验结果
     * @return 设备分页结果
     */
    @GetMapping({"/page", "/page/"})
    public AjaxResult<Page<GetMobilePageResp>> page(@Valid GetDeviceListPageReq req, BindingResult result) {
        Page<PageMobileDeviceDTO> page = new Page<>(req.getPageNum(), req.getPageSize());
        Page<PageMobileDeviceDTO> pageMobileDeviceDTOPage = mobileDeviceService.selectMobilePage(page, BeanUtil.copyProperties(req, SelectMobileListPageParam.class));
        return success(PropertyUtils.toBean(pageMobileDeviceDTOPage, GetMobilePageResp.class));
    }

    /**
     * 待分配设备信息分页查询
     *
     * @param allocationReq 待分配设备查询请求参数
     * @return 待分配设备分页结果
     */
    @GetMapping("/page/allocation")
    @PreAuthorize("@ss.hasPermission('device:allocation:page')")
    public Page<AllocationMobileResp> allocation(AllocationMobileReq allocationReq) {
        Page<MobileDevice> allocation = mobileDeviceService.allocation(BeanUtil.copyProperties(allocationReq, AllocationPageParam.class));
        return PropertyUtils.toBean(allocation, AllocationMobileResp.class);
    }

    /**
     * 设备信息详情查询
     *
     * @param deviceId 设备ID
     * @return 设备详情
     */
    @GetMapping({"/detail/{deviceId}", "/detail/{deviceId}/"})
    public AjaxResult<GetMobileDetailResp> detail(@PathVariable("deviceId") String deviceId) {
        log.info("开始获取设备详情,req:【{}】", deviceId);
        if (!StringUtils.isEmpty(deviceId)) {
            MobileDevice byId = mobileDeviceService.getById(deviceId);
            if (null != byId) {
                GetMobileDetailResp copy = BeanUtil.copyProperties(byId, GetMobileDetailResp.class);
                copy.setCategory(byId.getDeviceCategory());
                ArmServer armServer = armServerService.getById(byId.getArmId());
                if (null != armServer) {
                    copy.setProductType(armServer.getChipCode());
                    copy.setChipCode(armServer.getChipCode().name());
                    copy.setChipName(armServer.getArmName());
                }
                copy.setImgVersion(byId.getSystemImageSrc());
                log.info("获取设备详情结束,result:【{}】", JSON.toJSONString(copy));
                return success(copy);
            }
        }
        log.info("获取设备详情结束");
        return success();

    }

    /**
     * 设备信息更新
     *
     * @param req (支持关机/开机/重启/更换镜像/更新设备信息)
     * @return 操作结果
     */
    @PostMapping({"/update", "/update/"})
    public AjaxResult update(@Valid @RequestBody UpdateMobileDeviceReq req, BindingResult result) {
        if (req.getModifyDeviceInfoReq() != null) {
            validateOptionalPhoneNumber(req.getModifyDeviceInfoReq().getPhoneNumber());
        }
        log.info("开始更新设备状态, 指令：【{}】", req.getOperation());
        MobilePantJobResult<List<String>, List<String>, String> serviceResponse = mobileDeviceService.updateMobileDeviceByIds(
                PropertyUtils.toBean(req, UpdateMobileDeviceParam.class));
        if (!Objects.isNull(serviceResponse)) {
            // 失败原因里可能带“百度盒子/云机”等内部形态，对前端统一展示为“设备”
            serviceResponse.setEx(DeviceMessageUtils.sanitize(serviceResponse.getEx()));
            return success(serviceResponse);
        }
        log.info("单条或批量操作更改设备状态结束");
        return error();
    }

    /**
     * 删除设备信息
     *
     * @param delMobileDeviceReq 删除设备请求参数
     * @return 删除结果
     */
    @DeleteMapping({"/del", "/del/"})
    public AjaxResult del(@Valid @RequestBody DelMobileDeviceReq delMobileDeviceReq) {
        log.info("开始删除设备信息，req：【{}】", delMobileDeviceReq);
        if (mobileDeviceService.removeByIds(delMobileDeviceReq.getDeviceIds())) {
            log.info("操作成功。设备已被抹除");
            // TODO 删除容器 docker rmi -f con_id
            return success(true);
        }
        return error(I18nUtils.getMessage("error.device.delete.failed"));
    }

    /**
     * 获取设备uiTree.xml信息，字符串返回
     *
     * @param ip   设备IP
     * @param port 设备端口
     * @return 操作结果
     */
    @GetMapping("/uitree/xml_str/{ip}/{port}")
    public AjaxResult getMobileUiTreeXmlByIpWithPort(@PathVariable("ip") String ip, @PathVariable("port") String port/*, HttpServletResponse response*/) {
        log.info("开始获取Ui Tree Xml文件，入参Ip：[{}],Port: [{}]", ip, port);
        try {
            String s = mobileDeviceService.pullUiTree(ip, port);
            File file = new File(s);
            String xmlResult = FileUtil.readUtf8String(file);
            return success(xmlResult);
        } catch (Exception e) {
            log.error("获取ui tree xml文件失败,失败原因：【{}】", e.getMessage());
        }
        return error(I18nUtils.getMessage("error.ui.tree.xml.get.failed"));
    }

    /**
     * 获取设备uiTree.xml信息，文件流返回
     *
     * @param ip   设备IP
     * @param port 设备端口
     * @param response HTTP响应对象，用于流式输出XML文件
     */
    @GetMapping("/uitree/xml/{ip}/{port}")
    public void getMobileUiTreeXmlByIpWithPort(@PathVariable("ip") String ip, @PathVariable("port") String port, HttpServletResponse response) {
        log.info("开始获取Ui Tree Xml文件，入参Ip：[{}],Port: [{}]", ip, port);
        try {
            String s = mobileDeviceService.pullUiTree(ip, port);
            File file = new File(s);
            FileInputStream fis = new FileInputStream(file);
            response.setHeader("Content-Type", "application/octet-stream");
            response.setHeader("Content-Disposition", "attachment;filename=" + file.getName());
            IOUtils.copy(fis, response.getOutputStream());
            response.flushBuffer();
        } catch (Exception e) {
            log.error("获取ui tree xml文件失败,失败原因：【{}】", e.getMessage());
        }
    }

    /**
     * 获取设备uiTree.xml信息，json返回
     *
     * @param ip   设备IP
     * @param port 设备端口
     * @return 操作结果
     */
    @GetMapping({"/uitree/xml_json/{ip}/{port}", "/uitree/xml_json/{ip}/{port}/"})
    public AjaxResult getMobileUiTreeXmlByIpWithPortForJson(@PathVariable("ip") String ip, @PathVariable("port") String port) {
        log.info("开始获取Ui Tree Xml文件 json返回，入参Ip：[{}],Port: [{}]", ip, port);
        try {
            // 获取 UI 树
            String treeStr = mobileDeviceService.pullUiTree(ip, port);
            UiTreeNode uiTreeNode = XmlUtil.xmlToBean(treeStr);

            String screencap = mobileDeviceService.pullScreencap(ip, port);
            // 获取截图
            InputStream is = new BufferedInputStream(Files.newInputStream(Paths.get(screencap)));
            BufferedImage image = ImageIO.read(is);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(image, "png", baos);
            byte[] bytes = baos.toByteArray();
            String imgData = Base64.encode(bytes);

            UiTreeResp uiTreeResp = new UiTreeResp();
            uiTreeResp.setImgData(imgData);
            uiTreeResp.setUiTreeNode(uiTreeNode);

            return success(uiTreeResp);
        } catch (Exception e) {
            log.error("获取ui tree xml文件失败 json 返回,失败原因：【{}】", e.getMessage());
        }
        return error("获取ui_tree.xml for json 失败");
    }

    /**
     * 设备用户关联关系-更新
     *
     * @param orgReq 设备用户关联更新请求参数
     * @return 操作结果
     */
    @PostMapping({"/org/update", "/org/update/"})
//    @PreAuthorize("@ss.hasPermission('device:org:update')")
    public AjaxResult update(@Valid @RequestBody AddDeviceOrgReq orgReq) {
        log.info("开始更新设备关联关系，req:[{}]", JSON.toJSONString(orgReq));
        deviceOrgService.updateDeviceOrg(PropertyUtils.toBean(orgReq, UpdateDeviceOrgParam.class));
        log.info("开始新增设备关联关系结束");
        List<String> assignUsers = orgReq.getUserIds() != null && !orgReq.getUserIds().isEmpty()
                ? orgReq.getUserIds()
                : (orgReq.getUserId() == null ? List.of() : List.of(orgReq.getUserId()));
        reportDeviceOwnership(assignUsers,
                orgReq.getDeviceIds() == null ? 0 : orgReq.getDeviceIds().size(), true);
        return success();
    }

    private void reportDeviceOwnership(List<String> userIds, int deviceCount, boolean assigned) {
        if (userIds == null || userIds.isEmpty()) return;
        String operationId = UUID.randomUUID().toString();
        for (String userId : userIds) {
            try {
                NoticeReportParam param = new NoticeReportParam();
                param.setEventId("n7-device-" + operationId + "-" + userId);
                param.setNoticeType("N7");
                param.setPhase("open");
                param.setStage(assigned ? 3 : 2);
                param.setLevel(assigned ? "AMBER" : "NEUTRAL");
                param.setTitle(assigned ? "收到新分配设备" : "设备已被收回");
                param.setImpactText(assigned
                        ? "分配 " + deviceCount + " 台设备"
                        : "部分设备归属已收回");
                param.setActionText(assigned ? "查看设备" : "查看变更");
                param.setBizType("user");
                param.setBizId(userId);
                param.setAggregationKey("N7:device:" + operationId + ":" + userId);
                param.setReasonCode(assigned ? "ASSET_ASSIGNED" : "ASSET_REVOKED");
                param.setBizLink("/Device/MobileManage");
                param.setBadge(assigned);
                param.setTargetUserIds(List.of(userId));
                noticeCenterServiceProvider.getObject().report(param);
            } catch (Exception e) {
                log.warn("N7 设备归属通知失败, userId={}", userId, e);
            }
        }
    }

    /**
     * 设备用户关联关系-删除
     *
     * @param orgReq 删除设备关联请求参数
     * @return 操作结果
     */
    @DeleteMapping({"/org/del", "/org/del/"})
    @PreAuthorize("@ss.hasPermission('device:org:del')")
    public AjaxResult del(@Valid @RequestBody DelDeviceOrgReq orgReq) {
        log.info("开始删除设备关联关系，req:[{}]", JSON.toJSONString(orgReq));
        if (null != orgReq.getUserIds() && !orgReq.getUserIds().isEmpty() &&
                deviceOrgService.remove(new LambdaQueryWrapper<DeviceOrg>().in(DeviceOrg::getUserId, orgReq.getUserIds()))) {
            log.info("删除设备关联关系成功");
        }
        log.info("删除设备关联关系结束");
        reportDeviceOwnership(orgReq.getUserIds(), 0, false);
        return success();
    }

    /**
     * 设备用户关联关系-查询
     *
     * @param userId 用户ID
     * @return 用户设备关联信息
     */
    @GetMapping({"/org/{userId}", "/org/{userId}/"})
    public AjaxResult get(@PathVariable("userId") String userId) {
        log.info("开始获取用户【{}】设备关联关系", JSON.toJSONString(userId));
        List<DeviceOrg> list = deviceOrgService.getUserDeviceOrg(userId);
        GetUserControlMobileResp serviceResp = new GetUserControlMobileResp();
        serviceResp.setUserId(userId);
        if (null != list && !list.isEmpty()) {
            log.info("获取用户下设备关联关系成功， size:[{}]", list.size());
            DeviceOrg org = list.get(0);
            serviceResp.setIsHasAll(org.getIsHasAll());
            if (!org.getIsHasAll()) {
                List<Long> collect = list.stream().map(DeviceOrg::getDeviceId).collect(Collectors.toList());
                serviceResp.setDeviceIds(collect);
                log.info("获取用户下设备编号成功， serviceResp:[{}]", JSON.toJSONString(serviceResp));
            }
        }
        log.info("获取用户【{}】设备结束", userId);
        return success(serviceResp);
    }

    /**
     * 测试是否设备是否可以建立链接
     *
     * @param deviceId 设备编号
     * @return
     */
    @GetMapping({"/conn/{deviceId}", "/conn/{deviceId}/"})
    public AjaxResult testConnect(@PathVariable("deviceId") String deviceId) {
        log.info("测试设备是否可以建立链接,req:[{}]", deviceId);
        MobileDevice byId = mobileDeviceService.getById(deviceId);
        if (byId == null) {
            log.info("该设备不存在：【{}】", deviceId);
            return error(I18nUtils.getMessage("error.device.not.exists"));
        }
        try {
            String s = mobileDeviceService.wmByContainerId(byId.getDeviceIp(), byId.getDeviceCode());

            log.info("获取设备链接成功，msg:[{}]", JSON.toJSONString(s));
            return success();
        } catch (IOException e) {
            log.error("获取设备链接失败，msg:[{}]", e.getMessage());
        } catch (JSchException e) {
            throw new RuntimeException(e);
        }
        return error(I18nUtils.getMessage("error.device.link.failed"));
    }

//    /**
//     * 获取设备信息（拓展）
//     * @param getDevicesInfoReq
//     * @return
//     */
//    @GetMapping("/page/ex")
//    public AjaxResult getDevicesInfo(GetDevicesInfoReq getDevicesInfoReq) {
//        log.info("查询设备信息接口（无分页）：【{}】", JSON.toJSONString(getDevicesInfoReq));
//        AjaxResult serviceResponse = mobileDeviceService.selectDevicesEx(getDevicesInfoReq.getNodeMac(), getDevicesInfoReq.getConIdx(), getDevicesInfoReq.getDeployed());
//        if (serviceResponse.isError()) {
//            log.error("查询失败，失败原因：【{}】", serviceResponse.getMsg());
//            return error(serviceResponse.getMsg());
//        }
//        return success(serviceResponse.getData());
//    }

//    /**
//     * 设备信息更新（拓展）
//     * @param mobileReq
//     * @param result
//     * @return
//     */
//    @PostMapping({"/update/ex", "/update/ex/"})
//    public AjaxResult update(@Valid @RequestBody UpdateMobileExReq mobileReq, BindingResult result) {
//        log.info("修改设备数据库部署信息");
//        List<MobileDevice> list = mobileDeviceService.list(new LambdaQueryWrapper<MobileDevice>().eq(MobileDevice::getDeviceIp, mobileReq.getConIp()));
//        if (Objects.isNull(list) || list.isEmpty()) {
//            log.info("查询无果");
//            return error("查询无果");
//        }
//        list.forEach(mobileDevice -> mobileDevice.setDeployed(!mobileDevice.getDeployed()));
//        UpdateMobileExResp resp = new UpdateMobileExResp();
//        if (mobileDeviceService.updateBatchById(list)) {
//            resp.setSucces(list.size());
//        } else resp.setFailed(list.size());
//        log.info("修改设备数据库部署信息结束");
//        return success(resp);
//    }

    /**
     * 获取手机品牌列表
     *
     * @return 手机品牌列表
     * @throws IOException IO异常
     */
    @GetMapping(value = {"/brand/get", "/brand/get/"})
    public AjaxResult<GetMobileDeviceBrandResp> getMobileBrand() throws IOException {
        return success(getMobileDeviceBrand());
    }

    public static GetMobileDeviceBrandResp getMobileDeviceBrand() throws IOException {
        org.springframework.core.io.Resource nationResource = new ClassPathResource("mobile_categories.json");
//        File file = ResourceUtils.getFile("classpath:mobile_categories.json");
        GetMobileDeviceBrandResp resp = JSON.parseObject(nationResource.getInputStream(), StandardCharsets.UTF_8, GetMobileDeviceBrandResp.class, Feature.AutoCloseSource, Feature.AllowComment,
                Feature.AllowSingleQuotes, Feature.UseBigDecimal);

        // 对品牌标题进行国际化处理
        InternationalizedProcessing(resp);

        return resp;
    }

    public static GetMobileDeviceBrandResp getMobileDeviceCloudFutureBrand() throws IOException {
        org.springframework.core.io.Resource nationResource = new ClassPathResource("cloud_future_mobile_categories.json");
//        File file = ResourceUtils.getFile("classpath:mobile_categories.json");
        GetMobileDeviceBrandResp resp = JSON.parseObject(nationResource.getInputStream(), StandardCharsets.UTF_8, GetMobileDeviceBrandResp.class, Feature.AutoCloseSource, Feature.AllowComment,
                Feature.AllowSingleQuotes, Feature.UseBigDecimal);

        // 对品牌标题进行国际化处理
        InternationalizedProcessing(resp);

        return resp;
    }

    private static void InternationalizedProcessing(GetMobileDeviceBrandResp resp) {
        if (resp != null && resp.getMobileDeviceModels() != null) {
            for (GetMobileDeviceBrandResp.MobileDeviceModel model : resp.getMobileDeviceModels()) {
                if (model.getTitle() != null) {
                    String brandKey = "mobile.brand." + model.getBrand().toLowerCase();
                    String i18nTitle = I18nUtils.getMessage(brandKey);
                    // 如果找不到对应的国际化 key，则使用原 title
                    if (!brandKey.equals(i18nTitle)) {
                        model.setTitle(i18nTitle);
                    }
                }
            }
        }
    }

    /**
     * 获取云巅未来手机品牌列表
     *
     * @return GetMobileDeviceBrandResp
     * @throws IOException io异常
     */
    @GetMapping(value = {"/brand/future/get", "/brand/future/get"})
    public AjaxResult<GetMobileDeviceBrandResp> getCloudFutureMobileBrand() throws IOException {
        return success(getMobileDeviceCloudFutureBrand());
    }

    /**
     * Mock相关(开启、关闭)
     *
     * @param mockOperaReq Mock操作请求参数
     * @return Mock连接结果
     */
    @PostMapping({"/mock/opera", "/mock/opera/"})
    public AjaxResult getMockConn(@Valid @RequestBody GetMockOperaReq mockOperaReq) {
        GetMockOperaResp resp = new GetMockOperaResp();
        MobileDevice serviceResponse = mobileDeviceService.setProxyByDeviceId(mockOperaReq.getDeviceId(), mockOperaReq.getOperaState());
        if (Objects.isNull(serviceResponse)) {
            log.error("服务异常结束原因");
            return error();
        }
//      String replace = serviceResponse.getData().getDeviceIp().replace(".", "_");
//        String string = ;
//        resp.setWebSocketUrl(webSocketUrl.concat(serviceResponse.getConnPort()));
        resp.setDeviceTopic(mockOperaReq.getDeviceId().concat("_").concat(UUID.randomUUID().toString().substring(0, 5)));
        return success("设备[" + mockOperaReq.getDeviceId() + "]已建立链接", resp);
    }

    /**
     * 同步当前设备
     *
     * @return 同步结果
     */
    @GetMapping("/sync")
    public AjaxResult sync() {
        MobilePantJobResult<Integer, Integer, Integer> integerIntegerIntegerMobilePantJobResult = mobileDeviceService.expireDeviceScreenJob();
        return success(integerIntegerIntegerMobilePantJobResult);
    }

    /**
     * 新增真机设备
     *
     * @param req 新增真机设备请求参数列表
     * @return 新增的设备ID列表
     */
    @PostMapping({"/add", "/add/"})
    @PermitAll
    public AjaxResult<List<String>> add(@Valid @RequestBody List<AddMobileDeviceReq> req) {
        List<String> ids = mobileDeviceService.add(PropertyUtils.toBean(req, AddMobileDeviceParam.class));
        return success(ids);
    }

    /**
     * 一键新机
     *
     * @param newDeviceReq 一键新机请求参数
     * @return 操作结果
     * @throws IOException IO异常
     */
    @PutMapping({"/new", "/new/"})
    public AjaxResult<String> onClickNewDevice(@Valid @RequestBody OnClickNewDeviceReq newDeviceReq) throws IOException {
        validateOptionalPhoneNumber(newDeviceReq.getPhoneNumber());
        return success(
                mobileDeviceService.aiBoxOneClickNewDevice(BeanUtil.copyProperties(newDeviceReq, OnClickNewDeviceDTO.class))
        );
    }

    private void validateOptionalPhoneNumber(String phoneNumber) {
        if (phoneNumber == null || phoneNumber.isEmpty()) {
            return;
        }
        String normalized = phoneNumber.replaceAll("(?U)[\\s()-]", "");
        if (!PHONE_NUMBER.matcher(normalized).matches()) {
            throw new BusinessException(I18nUtils.getMessage("user.mobile.phone.number.not.valid"));
        }
    }

    /**
     * 批量一键新机
     *
     * @param newDeviceReq 批量一键新机请求参数
     * @return 批量操作结果汇总
     * @throws IOException IO异常
     */
    @PutMapping({"/new/batch", "/new/batch/"})
    public AjaxResult<BatchResultSummaryDTO> batchOnClickNewDevice(@Valid @RequestBody BatchOnClickNewDeviceReq newDeviceReq) throws IOException {
//        mobileDeviceService.batchAiBoxOneClickNewDevice(BeanUtil.copyProperties(newDeviceReq, BatchOnClickNewDeviceDTO.class));
        return success(mobileDeviceService.batchAiBoxOneClickNewDevice(BeanUtil.copyProperties(newDeviceReq, BatchOnClickNewDeviceDTO.class)));
    }


    /**
     * 生成设备信息
     *
     * @param generateDeviceInfo 生成设备信息请求参数
     * @return 生成的设备指纹信息
     * @throws IOException IO异常
     */
    @PutMapping({"/gen", "/gen/"})
    public AjaxResult<GenFingerDTO> generate(@Valid @RequestBody GenerateDeviceInfo generateDeviceInfo) throws IOException {
        return success(mobileDeviceService.genFinger(generateDeviceInfo.getNetOperator(), generateDeviceInfo.getId()));
    }


    /**
     * 查询设备数量
     *
     * @return 设备数量
     */
    @GetMapping("/count")
    public AjaxResult<Long> count() {
        long count = mobileDeviceService.countDeviceNum();
        return AjaxResult.success(null, count);
    }

    /**
     * 新增设备备注
     */
    @PostMapping({"/add/remark", "/add/remark/"})
    public AjaxResult addRemark(@Valid @RequestBody AddMobileDeviceRemarkReq req) {
        mobileDeviceService.addRemark(req.getDeviceId(), req.getRemark());
        return AjaxResult.success();
    }

    /**
     * 设备锁定和解锁
     *
     * @param req 入参信息
     * @return 设备ID
     */
    @PostMapping({"/lock", "/lock/"})
    public AjaxResult<String> lock(@Valid @RequestBody LockMobileDeviceReq req) {
        mobileDeviceService.lock(req.getDeviceIds(), req.getIsLock());
        return AjaxResult.success();
    }

    /**
     * 查询设备集合
     */
    @GetMapping({"/list", "/list/"})
    public AjaxResult<List<MobileDevice>> list() {
        List<MobileDevice> mobileDevices = mobileDeviceService.listDevice();
        return AjaxResult.success(mobileDevices);
    }

    /**
     * 查询设备是否绑定过账号
     */
    @GetMapping({"/isBind", "/isBind/"})
    public AjaxResult<String> isBind(@RequestParam("deviceId") String deviceId) {
        String isBind = mobileDeviceService.isBind(deviceId);
        return AjaxResult.success(isBind);
    }

    /**
     * 修改是否绑定过账号
     */
    @PostMapping({"/update/bind", "/update/bind/"})
    public AjaxResult updateBind(@Valid @RequestBody UpdateMobileDeviceBindReq req) {
        mobileDeviceService.updateBind(req.getDeviceId(), req.getIsBind());
        return AjaxResult.success();
    }

    /**
     * 根据设备id查询用户信息
     */
    @PostMapping({"/select/user", "/select/user/"})
    public AjaxResult<Page<UserInfoVO>> selectUser(@Valid @RequestBody SelectMobileDeviceUserReq req) {
        Page<UserInfoVO> userInfoVOS = mobileDeviceService.selectUser(req.getDeviceIds());
        return AjaxResult.success(userInfoVOS);
    }

    /**
     * 根据用户id查询设备信息
     */
    @PostMapping({"/select/device", "/select/device/"})
    public AjaxResult<Page<PageUserMobileDeviceDTO>> selectDevice(@Valid @RequestBody SelectUserMobileDeviceReq req) {
        Page<PageUserMobileDeviceDTO> pageMobileDeviceDTOS = mobileDeviceService.selectDevice(req.getUserIds());
        return AjaxResult.success(pageMobileDeviceDTOS);
    }

    /**
     * 按类别汇总分页查询设备
     */
    @GetMapping({"/page/category", "/page/category/"})
    public AjaxResult<Page<DeviceCategorySummaryResp>> pageByCategory(@Valid GetDeviceCategoryPageReq req, BindingResult result) {
        Page<DeviceCategorySummaryDTO> page = new Page<>(req.getPageNum(), req.getPageSize());
        SelectDeviceCategoryPageParam param = BeanUtil.copyProperties(req, SelectDeviceCategoryPageParam.class);
        Page<DeviceCategorySummaryDTO> resultPage = mobileDeviceService.selectDeviceCategoryPage(page, param);
        return success(PropertyUtils.toBean(resultPage, DeviceCategorySummaryResp.class));
    }
}

