package cn.callfans.admin.social.controller.admin.upload;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.enums.BusinessCode;
import cn.callfans.social.api.config.api.enums.UploadState;
import cn.callfans.social.api.config.api.dto.upload.UploadRecordsQueryDTO;
import cn.callfans.social.api.config.server.listener.excel.model.AccountExcelModel;
import cn.callfans.social.api.config.server.listener.excel.utils.ExcelContextUtil;
import cn.callfans.social.api.config.server.listener.excel.utils.RequestContextUtil;
import cn.callfans.social.api.config.api.repository.UploadRecordsRepository;
import cn.callfans.social.api.config.api.service.upload.UploadMangerService;
import cn.callfans.social.api.config.api.vo.UploadRecordsVO;
import cn.callfans.social.api.config.api.entities.UploadRecords;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.converters.longconverter.LongStringConverter;
import com.alibaba.excel.support.ExcelTypeEnum;
import com.alibaba.excel.write.style.column.LongestMatchColumnWidthStyleStrategy;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.metadata.IPage;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.*;

/**
 * 上传记录管理
 *
 * @author zhuyk
 * @since 2024-05-06
 */
@RestController
@RequestMapping("/social/upload-records")
public class UploadRecordsController {

    private static final Logger log = LoggerFactory.getLogger(UploadRecordsController.class);
    @Resource
    private UploadMangerService uploadMangerService;
    @Resource
    private UploadRecordsRepository recordsRepository;

    @Value("${callfans.error.file_path}")
    private String errorFilePath;
    
    @Resource
    private MessageSource messageSource;
    /**
     * 上传记录分页查询
     *
     * @param queryDTO 上传记录查询条件
     * @return 上传记录分页结果
     */
//    @DataScope
    @GetMapping("/page")
    @PreAuthorize("@ss.hasPermi('upload:records:list')")
    public AjaxResult<IPage<UploadRecordsVO>> page(UploadRecordsQueryDTO queryDTO) {
        log.info("开始查询用户下上传记录");
        IPage<UploadRecordsVO> uploadRecordsVOIPage = uploadMangerService.uploadRecordsPage(queryDTO);
        log.info("查询用户下上传记录结束");
        return AjaxResult.success(uploadRecordsVOIPage);
    }


    /**
     * 文件下载（下载上传失败的错误文件）
     *
     * @param id 上传记录id
     * @return 操作结果
     */
    @GetMapping("/download/{id}")
    @PreAuthorize("@ss.hasPermi('upload:records:export')")
    public AjaxResult downloadExcel(@PathVariable String id) {
        log.info("开始下载文件");
        UploadRecords uploadRecords = recordsRepository.getMapper().selectById(id);
        if (Objects.isNull(uploadRecords)) {
            log.error("根据ID查询无果，uploadId:{}", id);
            String message = messageSource.getMessage("upload.records.not.found.by.id",
                    new Object[]{id}, "根据ID查询无果，uploadId:" + id, LocaleContextHolder.getLocale());
            return AjaxResult.error(BusinessCode.PARAM_ERROR, message);
        }
        if (!UploadState.FAILED.equals(uploadRecords.getUpdateState())) {
            log.error("该记录非失败状态，无错误文件产生，uploadRecords:{}", JSON.toJSONString(uploadRecords));
            return AjaxResult.success();
        }
        String concat = errorFilePath.concat(uploadRecords.getFailedFile());
        File file = new File(concat);
        if (!file.exists()) {
            log.info("文件被删除");
            String message = messageSource.getMessage("file.already.deleted",
                    null, "文件已被删除", LocaleContextHolder.getLocale());
            return AjaxResult.error(BusinessCode.INVALIDAT_DATA, message);
        }
        HttpServletResponse response = RequestContextUtil.getResponse();
        try {
            ExcelContextUtil.setDownloadHeader(response, uploadRecords.getFailedFile());
            EasyExcel.write(response.getOutputStream()).autoCloseStream(true).withTemplate(file).excelType(ExcelTypeEnum.XLSX).needHead(false)
                    .sheet().doWrite(new ArrayList<>());
        } catch (IOException e) {
            log.error("文件下载发生异常，e:{}", e.getMessage());
        }
        log.info("文件下载结束");
        return AjaxResult.success();
    }

    /**
     * 下载账号导入模板
     * @param response HTTP响应对象
     * @throws IOException IO异常
     */
    @GetMapping("/download/temp")
    public void downloadTemp(HttpServletResponse response) throws IOException {
        // 获取当前请求的语言环境
        Locale locale = LocaleContextHolder.getLocale();

        // 获取国际化文件名
        String fileName = messageSource.getMessage("excel.filename.account.import.template",
                null, "账号导入模板", locale);

        ExcelContextUtil.setDownloadHeader(response, fileName);

        // 获取国际化Sheet名称
        String sheetName = messageSource.getMessage("excel.sheet.account.import",
                null, "账号数据", locale);

        // 获取国际化头部
        List<List<String>> localizedHead = getLocalizedAccountHead(AccountExcelModel.class, locale, messageSource);
        AccountExcelModel model = AccountExcelModel.builder()
                .verifiedLink("http://69.63.216.93:8128/api/pickup?email=LangshawRocky94@outlook.com")
                .verifiedKey("pass:verifiedKey")
                .nickName("example:1231").account("account-15931sad").accountPasswd("password").deviceIp("xx.xx.xx.x").emailPasswd("email-password")
                .area("china").remark("备注")
                .emailAddr("email-address")
                .build();
        // 输出 Excel
        EasyExcel.write(response.getOutputStream(), AccountExcelModel.class)
                .autoCloseStream(false) // 不要自动关闭，交给 Servlet 自己处理
                .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy()) // 基于 column 长度，自动适配。最大 255 宽度
                .registerConverter(new LongStringConverter()) // 避免 Long 类型丢失精度
                .head(localizedHead) // 使用国际化头部
                .sheet(sheetName) // 使用国际化Sheet名称
                .doWrite(List.of(model));
    }

    // 添加获取国际化头部的方法
    private List<List<String>> getLocalizedAccountHead(Class<?> headClass, Locale locale, MessageSource messageSource) {
        List<List<String>> headList = new ArrayList<>();

        // 定义字段与国际化键的映射关系
        Map<String, String> fieldKeyMap = new HashMap<>();
        fieldKeyMap.put("sn", "excel.header.account.sn");
        fieldKeyMap.put("account", "excel.header.account.username");
        fieldKeyMap.put("accountPasswd", "excel.header.account.password");
        fieldKeyMap.put("emailAddr", "excel.header.account.email");
        fieldKeyMap.put("emailPasswd", "excel.header.account.email.password");
        fieldKeyMap.put("twiceCheck", "excel.header.account.two.factor.auth");
        fieldKeyMap.put("deviceIdx", "excel.header.account.device.index");
        fieldKeyMap.put("deviceIp", "excel.header.account.device.ip");

        // 按ExcelProperty的index顺序排列字段
        // 创建一个临时映射存储索引和国际化标题的对应关系
        Map<Integer, String> indexToHeader = new HashMap<>();

        Field[] fields = headClass.getDeclaredFields();
        for (Field field : fields) {
            field.setAccessible(true);

            // 检查是否有ExcelProperty注解
            ExcelProperty excelProperty = field.getAnnotation(ExcelProperty.class);
            if (excelProperty != null) {
                int index = excelProperty.index();
                String fieldName = field.getName();

                if (fieldKeyMap.containsKey(fieldName)) {
                    String key = fieldKeyMap.get(fieldName);
                    String localizedHeader = messageSource.getMessage(key, null,
                            excelProperty.value()[0], locale); // 默认使用注解中的原始值
                    indexToHeader.put(index, localizedHeader);
                } else {
                    // 如果没有定义国际化键，则使用注解中的值
                    indexToHeader.put(index, excelProperty.value()[0]);
                }
            }
        }

        // 按索引排序并构建头部列表
        for (int i = 0; i < indexToHeader.size(); i++) {
            if (indexToHeader.containsKey(i)) {
                headList.add(Collections.singletonList(indexToHeader.get(i)));
            }
        }

        return headList;
    }

}
