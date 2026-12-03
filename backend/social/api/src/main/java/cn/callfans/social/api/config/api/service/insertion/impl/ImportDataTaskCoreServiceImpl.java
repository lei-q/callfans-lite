package cn.callfans.social.api.config.api.service.insertion.impl;

import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.entity.SysUsers;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.social.api.config.api.dto.forest.body.SysUserDTO;
import cn.callfans.social.api.config.api.dto.insertion.ImportDataTaskPageDTO;
import cn.callfans.social.api.config.api.entities.ImportDataTask;
import cn.callfans.social.api.config.api.repository.ImportDataTaskRepository;
import cn.callfans.social.api.config.api.service.insertion.ImportDataTaskCoreService;
import cn.callfans.social.api.config.api.vo.insertion.ImportDataTaskVO;
import cn.callfans.commons.local.ISysUserService;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.support.ExcelTypeEnum;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gy.oss.OssUtil;
import com.gy.oss.config.OssConfig;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;


@Service
@Slf4j
public class ImportDataTaskCoreServiceImpl implements ImportDataTaskCoreService {

    @Resource
    private ImportDataTaskRepository importDataTaskRepository;

    @Resource
    private MessageSource messageSource;

    @Resource
    private OssUtil ossUtil;

    @Resource
    private OssConfig ossConfig;

    private static final String BUCKET_NAME = "temp-file";

    @Resource
    private ISysUserService sysUserService;

    /**
     * 分页查询导入任务
     *
     * @param dto 查询参数
     * @return 结果
     */
    @Override
    public Page<ImportDataTaskVO> findImportTaskPage(ImportDataTaskPageDTO dto) {
        LambdaQueryWrapper<ImportDataTask> queryWrapper = new LambdaQueryWrapper<>();

        Long userId = SecurityUtils.getUserId();
        boolean isAdmin = SecurityUtils.isAdmin(userId);

        queryWrapper.eq(ObjectUtil.isNotEmpty(dto.getBusinessType()), ImportDataTask::getBusinessType, dto.getBusinessType())
                .eq(ObjectUtil.isNotEmpty(dto.getTaskId()), ImportDataTask::getId, dto.getTaskId());

        // 数据权限控制：admin用户查询全部，其他用户只能查询自己创建的数据
        if (!isAdmin) {
            queryWrapper.eq(ImportDataTask::getCreatorId, String.valueOf(userId));
        }

        queryWrapper.orderByDesc(ImportDataTask::getCreateTime);

        if (ObjectUtil.isNotEmpty(dto.getUserName())) {
            queryWrapper.inSql(ImportDataTask::getCreatorId,
                    "SELECT user_id FROM gy_gateway.sys_user WHERE user_name LIKE '%" + dto.getUserName() + "%' OR nick_name LIKE '%" + dto.getUserName() + "%'");
        }


        Page<ImportDataTask> taskPage = new Page<>(dto.getCurrent(), dto.getSize());
        Page<ImportDataTask> page = importDataTaskRepository.getService().page(taskPage, queryWrapper);

        Map<Long, String> creatorIdToNickNameMap = new HashMap<>();
        List<String> creatorIds = page.getRecords().stream()
                .map(ImportDataTask::getCreatorId)
                .filter(ObjectUtil::isNotEmpty)
                .distinct()
                .toList();

        if (CollUtil.isNotEmpty(creatorIds)) {
            try {
//                SysUserDTO sysUserDTO = new SysUserDTO();
//                sysUserDTO.setUserIds(creatorIds);
                SysUsers sysUsers = new SysUsers();
                sysUsers.setUserIds(creatorIds);
//                String token = SecurityUtils.getLoginUser().getToken();
                List<SysUser> sysUserList = sysUserService.selectUser(sysUsers);
                if (CollUtil.isNotEmpty(sysUserList)) {
                    creatorIdToNickNameMap = sysUserList.stream()
                            .collect(Collectors.toMap(
                                    SysUser::getUserId,
                                    user -> ObjectUtil.isNotEmpty(user.getNickName()) ? user.getNickName() : user.getUserName(),
                                    (v1, v2) -> v1
                            ));
                }
            } catch (Exception e) {
                log.error("查询创建人信息失败: {}", e.getMessage());
            }
        }

        Page<ImportDataTaskVO> resultPage = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        Map<Long, String> finalCreatorIdToNickNameMap = creatorIdToNickNameMap;
        List<ImportDataTaskVO> voList = page.getRecords().stream().map(task -> {
            ImportDataTaskVO vo = BeanUtil.toBean(task, ImportDataTaskVO.class);
            // 国际化状态
            String statusKey = "importDataTask." + task.getStatus().name().toLowerCase();
            String statusText = messageSource.getMessage(statusKey, null, task.getStatus().name(), LocaleContextHolder.getLocale());
            vo.setStatusName(statusText);

            // 国际化业务类型
            if (task.getBusinessType() != null) {
                String businessTypeKey = task.getBusinessType().getI18nKey();
                String businessTypeText = messageSource.getMessage(businessTypeKey, null, task.getBusinessType().name(), LocaleContextHolder.getLocale());
                vo.setBusinessType(businessTypeText);
            }

            String creatorId = task.getCreatorId();
            if (ObjectUtil.isNotEmpty(creatorId)) {
                vo.setUserName(finalCreatorIdToNickNameMap.getOrDefault(Long.valueOf(creatorId), "用户" + creatorId));
            }
            vo.setStatus(task.getStatus());
            String failedReason = task.getFailedReason();
            if (StrUtil.isNotBlank(failedReason) && failedReason.contains("处理异常:")) {
                // 提取"处理异常:"后面的具体异常信息
                int index = failedReason.indexOf("处理异常:");
                String exceptionMsg = failedReason.substring(index + "处理异常:".length()).trim();
                vo.setFailedReason(exceptionMsg);
            } else {
                vo.setFailedReason(failedReason);
            }
            return vo;
        }).toList();

        resultPage.setRecords(voList);
        return resultPage;
    }

    /**
     * 下载分析报告
     *
     * @param taskId   任务ID
     * @param response 响应
     */
    @Override
    public void downloadAnalysisReport(String taskId, HttpServletResponse response) {
        ImportDataTask task = importDataTaskRepository.getById(taskId);
        if (ObjectUtil.isEmpty(task) || !StringUtils.hasText(task.getReportFilePath())) {
            String message = messageSource.getMessage("report.file.not.exists",
                    null, "分析报告文件不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        try {
            // 从MinIO获取文件名（去除bucket前缀）
            String minioFileName = task.getReportFilePath();
            if (minioFileName.startsWith(BUCKET_NAME + "/")) {
                minioFileName = minioFileName.substring(BUCKET_NAME.length() + 1);
            }

            log.info("下载报告 - taskId: {}, reportFilePath: {}, minioFileName: {}",
                    taskId, task.getReportFilePath(), minioFileName);

            // 从MinIO下载文件
            try (InputStream inputStream = ossUtil.getObject(BUCKET_NAME, minioFileName)) {
                if (inputStream == null) {
                    log.error("MinIO中不存在文件: bucket={}, key={}", BUCKET_NAME, minioFileName);
                    String message = messageSource.getMessage("report.file.not.exists.in.minio",
                            null, "文件在MinIO中不存在", LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }

                // 读取原始数据(报告文件已存为 UTF-8 + BOM 的真 CSV,显式指定读取类型)
                List<?> rawData = EasyExcel.read(inputStream)
                        .excelType(ExcelTypeEnum.CSV)
                        .charset(StandardCharsets.UTF_8)
                        .headRowNumber(1)
                        .sheet()
                        .doReadSync();

                // 兼容处理：EasyExcel 无模型读取时可能返回 List<LinkedHashMap>
                List<List<String>> originalData = new ArrayList<>();
                for (Object row : rawData) {
                    if (row instanceof List) {
                        originalData.add((List<String>) row);
                    } else if (row instanceof Map) {
                        // LinkedHashMap 保持插入顺序，values() 可保证列顺序与文件一致
                        originalData.add(new ArrayList<>(((Map<?, String>) row).values()));
                    }
                }

                for (List<String> row : originalData) {
                    if (row.size() > 4) {
                        String expirationTime = row.get(4);
                        if (expirationTime != null && !expirationTime.isEmpty()) {
                            try {
                                // 处理ISO格式时间（带T）
                                if (expirationTime.contains("T")) {
                                    // 使用DateTimeFormatter解析ISO格式
                                    DateTimeFormatter[] formatters = {
                                            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
                                            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"),
                                            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH")
                                    };

                                    java.time.LocalDateTime dateTime = null;
                                    for (DateTimeFormatter formatter : formatters) {
                                        try {
                                            dateTime = java.time.LocalDateTime.parse(expirationTime, formatter);
                                            break;
                                        } catch (Exception e) {
                                            // 尝试下一个格式
                                        }
                                    }

                                    if (dateTime != null) {
                                        // 格式化为标准的 yyyy-MM-dd HH:mm:ss
                                        row.set(4, dateTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
                                    }
                                }
                            } catch (Exception e) {
                                log.warn("时间格式化失败: {}, error: {}", expirationTime, e.getMessage());
                            }
                        }
                    }
                }

                // 国际化错误原因列 (第 8 列，索引 7)
                for (List<String> row : originalData) {
                    if (row.size() > 7) {
                        String reason = row.get(7);
                        if (reason != null && !reason.isEmpty()) {
                            row.set(7, translateErrorReason(reason));
                        }
                    }
                }

                // 生成下载文件名：如果reportFileName为空，则使用默认文件名
                String downloadFileName;
                if (StringUtils.hasText(task.getReportFileName())) {
                    // 确保文件名以.csv结尾
                    downloadFileName = task.getReportFileName().endsWith(".csv") ?
                            task.getReportFileName() :
                            task.getReportFileName().replaceAll("\\.(csv|xls|xlsx)$", "") + ".csv";
                } else {
                    // 根据业务类型生成文件名
                    String businessTypeName = task.getBusinessType() != null ?
                            task.getBusinessType().name() : "IMPORT";
                    downloadFileName = businessTypeName + "_失败记录_" +
                            java.time.LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + ".csv";
                }

                // 设置响应头 - CSV文件（UTF-8 with BOM）
                response.setContentType("text/csv");
                response.setCharacterEncoding("UTF-8");

                String fileName = URLEncoder.encode(downloadFileName, StandardCharsets.UTF_8).replaceAll("\\+", "%20");
                response.setHeader("Content-Disposition", "attachment; filename=\"" + fileName + "\"; filename*=UTF-8''" + fileName);

                // 国际化表头
                List<List<String>> internationalHeader = generateInternationalHeader();

                // 写入CSV文件 - 手写 RFC 4180 CSV(UTF-8 + BOM + CRLF)
                // 不再用 EasyExcel.excelType(CSV),该模式下输出不稳定,Excel 会报
                // "文件格式和扩展名不匹配"。直接写裸 CSV,Excel 看到 BOM 即可正确识别 UTF-8。
                writeCsvToResponse(response, internationalHeader, originalData);
            }

        } catch (IOException e) {
            log.error("下载分析报告失败 - taskId: {}", taskId, e);
            String message = messageSource.getMessage("download.report.failed",
                    null, "下载分析报告失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }


    /**
     * 翻译错误原因
     */
    private String translateErrorReason(String reason) {
        Locale locale = LocaleContextHolder.getLocale();
        String rowNum = extractRowNumber(reason);

        if (reason.contains("ip 地址为空")) {
            return messageSource.getMessage("import.error.ip.empty", new Object[]{rowNum}, reason, locale);
        } else if (reason.contains("ip 地址已存在")) {
            return messageSource.getMessage("import.error.ip.exists", new Object[]{rowNum}, reason, locale);
        } else if (reason.contains("ip 地址格式错误") && !reason.contains("节点")) {
            return messageSource.getMessage("import.error.ip.format", new Object[]{rowNum}, reason, locale);
        } else if (reason.contains("节点") && reason.contains("格式错误")) {
            return messageSource.getMessage("import.error.node.ip.format", new Object[]{rowNum}, reason, locale);
        } else if (reason.contains("地区名称为空")) {
            return messageSource.getMessage("import.error.area.empty", new Object[]{rowNum}, reason, locale);
        } else if (reason.contains("地区名称不能超过")) {
            return messageSource.getMessage("import.error.area.length", new Object[]{rowNum}, reason, locale);
        } else if (reason.contains("协议类型为空")) {
            return messageSource.getMessage("import.error.agreement.empty", new Object[]{rowNum}, reason, locale);
        } else if (reason.contains("协议不能超过")) {
            return messageSource.getMessage("import.error.agreement.length", new Object[]{rowNum}, reason, locale);
        } else if (reason.contains("到期时间为空")) {
            return messageSource.getMessage("import.error.expiration.empty", new Object[]{rowNum}, reason, locale);
        } else if (reason.contains("网络链接为空")) {
            return messageSource.getMessage("import.error.network.link.empty", new Object[]{rowNum}, reason, locale);
        } else if (reason.contains("网络链接不能超过")) {
            return messageSource.getMessage("import.error.network.link.length", new Object[]{rowNum}, reason, locale);
        } else if (reason.contains("处理异常")) {
            // 提取异常信息
            String exceptionMsg = reason.replace("处理异常: ", "");
            return messageSource.getMessage("import.error.process.exception", new Object[]{rowNum, exceptionMsg}, reason, locale);
        }

        return reason;
    }

    /**
     * 从错误原因中提取行号
     */
    private String extractRowNumber(String reason) {
        Pattern pattern = Pattern.compile("第\\s*(\\d+)\\s*行");
        Matcher matcher = pattern.matcher(reason);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return "0";
    }

    /**
     * 生成国际化报告表头
     */
    private List<List<String>> generateInternationalHeader() {
        List<List<String>> head = new ArrayList<>();
        Locale locale = LocaleContextHolder.getLocale();
        head.add(List.of(Optional.ofNullable(messageSource.getMessage("import.report.header.ip", null, "IP地址", locale)).orElse("IP地址")));
        head.add(List.of(Optional.ofNullable(messageSource.getMessage("import.report.header.node_ip", null, "节点IP", locale)).orElse("节点IP")));
        head.add(List.of(Optional.ofNullable(messageSource.getMessage("import.report.header.area", null, "地区", locale)).orElse("地区")));
        head.add(List.of(Optional.ofNullable(messageSource.getMessage("import.report.header.protocol", null, "协议类型", locale)).orElse("协议类型")));
        head.add(List.of(Optional.ofNullable(messageSource.getMessage("import.report.header.expiration_time", null, "到期时间", locale)).orElse("到期时间")));
        head.add(List.of(Optional.ofNullable(messageSource.getMessage("import.report.header.network_link", null, "网络链接", locale)).orElse("网络链接")));
        head.add(List.of(Optional.ofNullable(messageSource.getMessage("import.report.header.remark", null, "备注", locale)).orElse("备注")));
        head.add(List.of(Optional.ofNullable(messageSource.getMessage("import.report.header.error_reason", null, "错误原因", locale)).orElse("错误原因")));
        return head;
    }

    /**
     * 将国际化表头 + 数据行写出为 RFC 4180 CSV 到 HTTP 响应流。
     * <p>
     * 背景：原实现用 {@code EasyExcel.write(os).excelType(CSV)} 重写报告时，产物在
     * 某些 Excel 版本下被认为不是合规 CSV，会弹"文件格式和扩展名不匹配"。
     * 这里改成手写 UTF-8 + BOM + CRLF 的纯 CSV，Excel 看到首 3 字节 BOM 后会
     * 自动按 UTF-8 解析，避免中文乱码和格式警告。
     *
     * @param response          HTTP 响应
     * @param internationalHeader 表头：{@code List<List<String>>}，每个内层列表是一行（通常每行 1 格），
     *                           此处按行依次写出，多行表头会在 CSV 中产生多行。
     * @param originalData      数据行：每行是一组单元格
     */
    private void writeCsvToResponse(HttpServletResponse response,
                                    List<List<String>> internationalHeader,
                                    List<List<String>> originalData) throws IOException {
        // UTF-8 BOM：让 Excel 自动识别 UTF-8
        byte[] bom = new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        response.getOutputStream().write(bom);

        try (BufferedWriter bw = new BufferedWriter(
                new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8))) {
            if (internationalHeader != null && !internationalHeader.isEmpty()) {
                // EasyExcel 的 List<List<String>> 表头写法：每个内层列表是一行（通常 1 格）。
                // 此处按行依次写出，多行表头会在 CSV 中产生多行。
                for (List<String> headerRow : internationalHeader) {
                    if (headerRow != null) {
                        writeCsvRow(bw, headerRow);
                    }
                }
            }
            if (originalData != null) {
                for (List<String> row : originalData) {
                    writeCsvRow(bw, row);
                }
            }
            bw.flush();
        }
    }

    /**
     * 写出一行 CSV（单元格间以逗号分隔，行终止符 CRLF）。
     */
    private static void writeCsvRow(java.io.Writer w, List<String> row) throws IOException {
        if (row == null) {
            w.write("\r\n");
            return;
        }
        for (int i = 0; i < row.size(); i++) {
            if (i > 0) {
                w.write(',');
            }
            w.write(escapeCsvField(row.get(i)));
        }
        w.write("\r\n");
    }

    /**
     * 按 RFC 4180 转义 CSV 单元格：包含逗号/引号/换行时用双引号包裹，内部双引号转义为两个双引号。
     */
    private static String escapeCsvField(String value) {
        if (value == null) {
            return "";
        }
        boolean needQuote = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == ',' || c == '"' || c == '\n' || c == '\r') {
                needQuote = true;
                break;
            }
        }
        if (needQuote) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }


}
