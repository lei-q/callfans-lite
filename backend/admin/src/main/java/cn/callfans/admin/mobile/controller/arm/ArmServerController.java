package cn.callfans.admin.mobile.controller.arm;

import cn.callfans.admin.mobile.controller.arm.req.AddOrEditArmReq;
import cn.callfans.admin.mobile.controller.arm.req.BoardArmReq;
import cn.callfans.admin.mobile.controller.arm.req.GetArmListPageReq;
import cn.callfans.admin.mobile.controller.arm.resp.GetARMIpRespVo;
import cn.callfans.admin.mobile.controller.arm.resp.GetArmDetailResp;
import cn.callfans.admin.mobile.controller.arm.resp.GetArmListPageResp;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.commons.utils.http.HttpUtils;
import cn.callfans.framework.config.IpValidator;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.enums.OperateEnum_ARM;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.arm.dto.ArmListDTO;
import cn.callfans.mobile.api.service.arm.dto.PageSelectArmDTO;
import cn.callfans.mobile.api.service.arm.param.PageSelectArmParam;
import cn.callfans.mobile.api.service.arm.param.UpdateArmParam;
import cn.callfans.mobile.api.service.arm.template.ArmExcelModel;
import cn.callfans.mobile.server.impl.forest.client.MobileRpaService;
import cn.hutool.core.bean.BeanUtil;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.converters.longconverter.LongStringConverter;
import com.alibaba.excel.write.style.column.LongestMatchColumnWidthStyleStrategy;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import static cn.callfans.commons.core.domain.AjaxResult.error;
import static cn.callfans.commons.core.domain.AjaxResult.success;

/**
 *  服务器信息前端控制器
 *
 * @author zhuyakang
 * @since 2023-12-20
 */
@Slf4j
@RestController
@RequestMapping("/mcc/api/arm")
public class ArmServerController {

    @Resource
    private IArmServerService armServerService;

    @Resource
    private IArmNodesService armNodesService;

    @Resource
    private MobileRpaService mobileRpaService;

    @Value("${mobile.bmc.default-url}")
    private String bmcDefaultUrl;

    /**
     * ARM服务器更新接口
     *
     * @param updArmInfoReq ARM服务器更新请求参数
     * @param result 绑定校验结果
     * @return ARM服务器ID
     */
    @PostMapping({"/update", "/update/"})
    public AjaxResult<Long> add(@Valid @RequestBody AddOrEditArmReq updArmInfoReq, BindingResult result) {
        log.info("开始更新ARM服务器信息：【{}】", JSONObject.toJSONString(updArmInfoReq));
        UpdateArmParam bean = PropertyUtils.toBean(updArmInfoReq, UpdateArmParam.class);
        bean.setChipCode(updArmInfoReq.getChipCode());
        Long serviceResponse = armServerService.addOrEditArmInfo(bean);
        log.info("服务器信息更新结束");
        return success(serviceResponse);
    }

    /**
     * 修改Board映射集合
     *
     * @param armReq 板卡映射请求参数
     * @return 操作结果
     */
    @PutMapping("/board")
    public AjaxResult boardArm(@Valid @RequestBody BoardArmReq armReq) {
        List<ArmNodes> nodes = armNodesService.list(Wrappers.lambdaQuery(ArmNodes.class).in(ArmNodes::getArmId, armReq.getArmIds()));
        if (Objects.isNull(nodes) || nodes.isEmpty()) {
            return success();
        }
        mobileRpaService.syncNodes(nodes);
        return success();
    }

    /**
     * ARM服务器详情查询
     *
     * @param id ARM服务器ID
     * @return ARM服务器详情
     */
    @GetMapping({"/get/{armId}", "/get/{armId}/"})
    public AjaxResult<GetArmDetailResp> get(@PathVariable("armId") String id) {
        ArmServer byId = armServerService.getById(id);
        if (null == byId) return error(I18nUtils.getMessage("error.query.result.empty"));
        GetArmDetailResp bean = PropertyUtils.toBean(byId, GetArmDetailResp.class);
        return success(bean.setArmId(byId.getId().toString()));
    }


    /**
     * 服务器分页查询
     *
     * @param pageReq ARM服务器分页查询请求参数
     * @param result 绑定校验结果
     * @return ARM服务器分页结果
     */
    @GetMapping(value = {"/page", "/page/"})
    public AjaxResult<Page<GetArmListPageResp>> page(@Valid GetArmListPageReq pageReq, BindingResult result){
        log.info("开始查询服务器列表信息, req: [{}]", JSON.toJSONString(pageReq));
        PageSelectArmParam param = BeanUtil.copyProperties(pageReq, PageSelectArmParam.class);
        Page<PageSelectArmDTO> page = new Page<>(pageReq.getPageNum(), pageReq.getPageSize());
        Page<PageSelectArmDTO> pageSelectArmDTOPage = armServerService.selectPage(page, param);
        Page<GetArmListPageResp> respList = PropertyUtils.toBean(pageSelectArmDTOPage, GetArmListPageResp.class);
        log.info("查询服务器列表信息结束");
        return success(respList);
    }

    /**
     * 获取服务器配置信息
     *
     * @param ip ARM服务器IP地址
     * @return 服务器配置信息
     */
    @GetMapping({"/config/{ip}", "/config/{ip}/"})
    public AjaxResult getConfiguration(@PathVariable("ip") String ip) {
        log.info("开始获取ip：[{}]配置信息", ip);
//        if (NetUtil.isOpen(NetUtil.createAddress(ip, )))
        try {
            String concat = "http://".concat(ip).concat(bmcDefaultUrl).concat(OperateEnum_ARM.CPU.getInstruct());
            String s = HttpUtils.sendGet(concat);
            if (!StringUtils.isEmpty(s)) {
                return success(s.replace("lscpu\n", ""));
            }
        } catch (Exception e) {
            String concat = "http://".concat(ip).concat("/version");
            String s = HttpUtils.sendGet(concat);
            if (!StringUtils.isEmpty(s)) {
                return success(s);
            }
        }
        return success();
    }

    /**
     * 删除服务器信息
     *
     * @param armId ARM服务器ID
     * @return 删除结果
     */
    @DeleteMapping({"/del/{armId}", "/del/{armId}/"})
    public AjaxResult del(@PathVariable("armId") String armId) {
        log.info("开始删除ARM服务器信息，req:[{}]", armId);
        Boolean response = armServerService.delArmServerById(armId);
        log.info("删除ARM服务器信息结束");
        return success(true);
    }

    /**
     * 下载服务器导出模板
     *
     * @param response HTTP响应对象，用于流式输出Excel模板
     * @throws IOException IO异常
     */
    @GetMapping({"/download/temp", "/download/temp/"})
    public void downArmTemplate(HttpServletResponse response) throws IOException {
        response.setCharacterEncoding("UTF-8");

        // 获取语言环境
        String lang = LocaleContextHolder.getLocale().toString();
        boolean isEn = lang.startsWith("en");
        boolean isZhTW = lang.startsWith("zh_TW") || lang.startsWith("zh_HK");

        // 国际化数据
        String filename = isEn ? "arm_template_en.xlsx" : (isZhTW ? "arm_template_zh_tw.xlsx" : "arm_template.xlsx");
        String sheetName = isEn ? "Sheet" : "sheet";

        // 按顺序定义表头
        String[] headers = isEn ? new String[]{
                "*IP Address", "Name", "Manufacturer", "Configuration Info",
                "Machine Room", "Manager", "Description", "*Chip Type",
                "*Username", "*Password","armArea"
        } : (isZhTW ? new String[]{
                "*IP 地址", "名稱", "廠商", "配置信息",
                "所屬機房", "管理人員", "描述", "*芯片類型",
                "*用戶名", "*密碼", "區域"
        } : new String[]{
                "*IP", "名称", "厂商", "配置信息",
                "所属机房", "管理人员", "描述", "*芯片类型",
                "*用户名", "*密码", "区域"
        });

        response.setHeader("Content-Disposition", "attachment;filename=" +
                URLEncoder.encode(filename, StandardCharsets.UTF_8));
        response.setContentType("application/vnd.ms-excel;charset=UTF-8");

        EasyExcel.write(response.getOutputStream(), ArmExcelModel.class)
                .autoCloseStream(false)
                .head(head(headers))
                .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                .registerConverter(new LongStringConverter())
                .sheet(sheetName)
                .doWrite(new ArrayList<ArmExcelModel>());
    }

    /**
     * 自定义表头
     */
    private List<List<String>> head(String[] headers) {
        List<List<String>> allHeaders = new ArrayList<>();
        for (String header : headers) {
            List<String> headerList = new ArrayList<>();
            headerList.add(header);
            allHeaders.add(headerList);
        }
        return allHeaders;
    }

    /**
     * 服务器模板导入
     *
     * @param file 上传的模板信息文件
     * @return 导入结果
     */
    @PostMapping({"/upload", "/upload/"})
    public AjaxResult upload(@RequestParam("file") MultipartFile file) {
        log.info("开始导入ARM服务器模板信息");
        if (file.isEmpty() || !Objects.requireNonNull(file.getOriginalFilename()).endsWith(".xlsx")) {
            log.info("上传文件格式错误");
            return error(I18nUtils.getMessage("error.upload.file.format.error"));
        }
        List<ArmExcelModel> armExcelModels = null;

        try {
            armExcelModels = armServerService.readExcelFile(file);
        } catch (IOException e) {
            log.error("获取excel文件信息失败，e:[{}]", e.getMessage());
        }
        if (null == armExcelModels || armExcelModels.isEmpty()) {
            log.info("解析模板文件数据为空，程序结束");
            return error(I18nUtils.getMessage("error.upload.file.data.empty"));
        }
        List<ArmServer> armServers = PropertyUtils.toBean(armExcelModels, ArmServer.class);
        List<String> armIps = armServers.stream().map(ArmServer::getAddress).filter(IpValidator::validator).collect(Collectors.toList());
        List<ArmServer> alreadyExistsArms = armServerService.list(new LambdaQueryWrapper<ArmServer>().in(ArmServer::getAddress, armIps));
        if (null != alreadyExistsArms&& !alreadyExistsArms.isEmpty()) {
            List<String> alreadyExistsIps = alreadyExistsArms.stream().map(ArmServer::getAddress).collect(Collectors.toList());
            log.info("已存在IP信息，ips:[{}]", alreadyExistsIps);
            armServers.removeIf(arm -> alreadyExistsIps.contains(arm.getAddress()));
        }
        String serviceResponse = armServerService.doImportArmInfoByList(armServers);
//        if (serviceResponse.isError()) {
//            log.error("导入ARM服务器模板信息失败，错误原因：{}", serviceResponse.getMsg());
//            return error(serviceResponse.getMsg());
//        }
        log.info("导入ARM服务器模板信息结束");
        return success(serviceResponse);
    }


    /**
     * 获取armIP列表
     *
     * @param armIp ARM服务器IP（模糊过滤，可选）
     * @return ARM服务器IP列表
     */
    @GetMapping(value = {"/get", "/list/"})
    public AjaxResult<List<GetARMIpRespVo>> list(String armIp) {
        log.info("开始获取arm服务器列表");
        List<ArmListDTO> response = armServerService.all(armIp);
        log.info("获取arm服务器列表结束");
        return success(PropertyUtils.toBean(response, GetARMIpRespVo.class));
    }
}

