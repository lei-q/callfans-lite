package cn.callfans.admin.mobile.controller.arm;

import cn.callfans.admin.mobile.controller.arm.req.GetNodePageReq;
import cn.callfans.admin.mobile.controller.arm.req.UpdateNodeReq;
import cn.callfans.admin.mobile.controller.arm.resp.GetNodeIpRespVo;
import cn.callfans.admin.mobile.controller.device.req.ReloadDeviceReq;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.arm.dto.PageSelectNodeDTO;
import cn.callfans.mobile.api.service.arm.param.ListNodeParam;
import cn.callfans.mobile.api.service.arm.param.ReloadNodeParam;
import cn.callfans.mobile.api.service.arm.param.SelectPageNodeParam;
import cn.callfans.mobile.api.service.arm.template.ArmNodeExcelModel;
import cn.hutool.core.bean.BeanUtil;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.write.style.column.LongestMatchColumnWidthStyleStrategy;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static cn.callfans.commons.core.domain.AjaxResult.error;
import static cn.callfans.commons.core.domain.AjaxResult.success;

/**
 * ARM服务器节点相关前端控制器
 */
@Slf4j
@RestController
@RequestMapping("/mcc/api/node")
public class ArmNodeController {

    @Resource
    private IArmServerService armServer;
    @Resource
    private IArmNodesService armNodesService;

    /**
     * 节点信息列表查询
     *
     * @param nodePageReq 分页查询服务器节点入参
     * @return 返回节点列表信息
     */
    @GetMapping(value = {"/page", "/page/"})
    public AjaxResult<Page<PageSelectNodeDTO>> page(GetNodePageReq nodePageReq) {
        log.info("开始查询节点列表信息：【{}】", JSON.toJSONString(nodePageReq));
        BeanUtil.copyProperties(nodePageReq, SelectPageNodeParam.class);
        SelectPageNodeParam copy = BeanUtil.copyProperties(nodePageReq, SelectPageNodeParam.class);
        Page<PageSelectNodeDTO> page = new Page<>(nodePageReq.getPageNum(), nodePageReq.getPageSize());
        Page<PageSelectNodeDTO> pageSelectNodeDTOPage = armNodesService.selectNodePage(page, copy);
        log.info("节点列表信息查询结束");
        return success(pageSelectNodeDTOPage);//ResponseUtils.getSuccessResponsePage(pageResp, pageSelectNodeDTOPage.getTotal(), pageSelectNodeDTOPage.hasNext(), pageSelectNodeDTOPage.getPages());
    }

    /**
     * 下载节点导出模板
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
        String filename = isEn ? "arm_node_template_en.xlsx" : (isZhTW ? "arm_node_template_zh_tw.xlsx" : "arm_node_template.xlsx");
        String sheetName = isEn ? "Sheet" : "sheetName";

        // 按顺序定义表头
        String[] headers = isEn ? new String[]{
                "Node Code", "Node MAC Address", "*Node IP", "Gateway", "*Server IP", "*Board SN"
        } : (isZhTW ? new String[]{
                "節點序號", "節點 MAC 地址", "*節點 IP", "節點網關", "*服務器 IP", "*核心板 SN"
        } : new String[]{
                "节点序号", "节点 MAC 地址", "*节点 IP", "节点网关", "*服务器 IP", "*核心板 SN"
        });

        response.setHeader("Content-Disposition", "attachment;filename=" +
                URLEncoder.encode(filename, StandardCharsets.UTF_8));
        response.setContentType("application/vnd.ms-excel;charset=UTF-8");

        EasyExcel.write(response.getOutputStream(), ArmNodeExcelModel.class)
                .autoCloseStream(false)
                .head(head(headers))
                .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                .sheet(sheetName)
                .doWrite(new ArrayList<ArmNodeExcelModel>());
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
     * 节点及设备信息模板导入
     *
     * @param file 导入信息模板
     * @return 操作结果
     */
    @PostMapping({"/upload", "/upload/"})
    public AjaxResult upload(@RequestParam("file") MultipartFile file) {
        log.info("开始导入节点及设备信息");
        if (file.isEmpty() || !Objects.requireNonNull(file.getOriginalFilename()).endsWith(".xlsx")) {
            log.info("上传文件格式错误");
            return error(I18nUtils.getMessage("error.upload.file.format.error"));
        }
        List<ArmNodeExcelModel> armNodeExcelModels = null;
        try {
            armNodeExcelModels = armNodesService.readExcelFile(file);
        } catch (IOException e) {
            log.error("解析模板文件数据为空，程序结束");
            return error(I18nUtils.getMessage("error.upload.file.data.empty"));
        }

        if (armNodesService.updateNodeAndMobileBatchFromUpload(armNodeExcelModels)) {
            return error();
        }
        return success();
    }

    /**
     * 服务器节点操作
     *
     * @param nodeReq 入参信息
     * @return 操作结果
     */
    @PostMapping({"/update", "/update/"})
    public AjaxResult<Boolean> update(@RequestBody UpdateNodeReq nodeReq) {
        log.info("开始对节点进行开关、重启操作：【{}】", JSON.toJSONString(nodeReq));
        List<ArmNodes> list = armNodesService.listByListNodeParam(ListNodeParam.builder().nodeIds(nodeReq.getNodeIds()).build());
        if (armNodesService.updateNodeRunStateBatch(list, nodeReq.getOperation())) {
            log.error("节点操作失败");
            return error();
        }
        log.info("节点操作结束");
        return success(true);
    }

    /**
     * 获取支持的芯片列表
     *
     * @return 芯片列表
     */
    @GetMapping({"/chip_type/get", "/chip_type/get/"})
    public AjaxResult<Map<String, List<String>>> getChipType() {
        Map<String, List<String>> objectObjectHashMap = new HashMap<>();
        objectObjectHashMap.put("chipTypes", Arrays.asList("3588", "3399"));
        return success(objectObjectHashMap);
    }


    /**
     * 管理人员使用，推送端口python环境
     *
     * @param armId ARM服务器ID
     * @return 推送结果
     */
    @PutMapping("/admin/push/{armId}")
    public AjaxResult<Boolean> push(@PathVariable Long armId) {
        ArmServer byId = armServer.getById(armId);
        List<ArmNodes> list = armNodesService.listByListNodeParam(ListNodeParam.builder().armId(armId).deviceStateEnum(DeviceStateEnum.ONLINE).build());
        armNodesService.pushScript(byId, list);
        log.info("推送完成");
        return success(true);
    }

    /**
     * 重新加载获取某节点下设备信息
     *
     * @param reloadDeviceReq 重新加载设备请求参数
     * @param result 绑定校验结果
     * @return 重新加载结果
     */
    @PostMapping({"/reload", "/reload/"})
    public AjaxResult reloadDeviceFormNodes(@Valid @RequestBody ReloadDeviceReq reloadDeviceReq, BindingResult result) {
        log.info("开始更新【{}】下节点【{}】设备信息", reloadDeviceReq.getArmId(), reloadDeviceReq.getNodeIds());
        armNodesService.reload(BeanUtil.copyProperties(reloadDeviceReq, ReloadNodeParam.class));
        return success(I18nUtils.getMessage("success.node.reload"));
    }

    /**
     * 重启节点端口代理服务
     *
     * @param id ARM服务器ID
     * @return 操作结果
     */
    @PutMapping("/admin/restart/{armId}")
    public AjaxResult<Boolean> restartNodeMapping(@PathVariable("armId") Long id) {
        log.info("开始重启下节点端口映射");
        armNodesService.restartMappingServer(id, null);
        log.info("重启节点任务结束");
        return success(true);
    }


    /**
     * 获取armIP列表
     *
     * @param armId ARM服务器ID
     * @return 节点IP列表
     */
    @GetMapping("/get/{armId}")
    public AjaxResult<GetNodeIpRespVo> list(@PathVariable("armId") String armId) {
        List<ArmNodes>nodesByArmId = armNodesService.getNodesByArmId(armId);
        List<GetNodeIpRespVo.NodeInfo> nodeInfos = new ArrayList<>();
        if (!nodesByArmId.isEmpty()) {
            nodesByArmId.forEach(node -> {
                nodeInfos.add(GetNodeIpRespVo.NodeInfo.builder().nodeId(String.valueOf(node.getId())).nodeCode(String.valueOf(node.getNodeCode()))
                        .nodeIp(node.getNodeAddress()).build());
            });
        }
        return success(GetNodeIpRespVo.builder().nodeInfos(nodeInfos).build());
    }


}
