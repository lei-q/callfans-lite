package cn.callfans.social.api.config.server.listener.excel.utils;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.UploadRecordsRepository;
import cn.callfans.social.api.config.server.listener.AccountExcelListener;
import cn.callfans.social.api.config.server.listener.excel.model.AccountExcelModel;
import cn.callfans.social.api.config.server.listener.excel.model.ExcelLineResult;
import cn.hutool.extra.spring.SpringUtil;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.converters.longconverter.LongStringConverter;
import com.alibaba.excel.read.metadata.ReadSheet;
import com.alibaba.excel.util.StringUtils;
import com.alibaba.excel.write.builder.ExcelWriterBuilder;
import com.alibaba.excel.write.style.column.LongestMatchColumnWidthStyleStrategy;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月10日 16:59
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class ExcelUtil /*extends ExcelUtils */{

    private static final Logger log = LoggerFactory.getLogger(ExcelUtil.class);

    private static final String FAIL_FILE_PATH;

    static {

        FAIL_FILE_PATH = SpringUtil.getProperty("callfans.error.file_path");
        File file = new File(FAIL_FILE_PATH);
        if (!file.exists()) {
            file.mkdirs();
        }
    }
    /**
     * 导入, 标题行默认为1
     *
     * @param file      文件
     * @param pojoClass 实体类
     * @param consumer  消费数据, 执行SQL逻辑或其他逻辑等等,
     *                  如果抛出RuntimeException异常, 则异常message将作为Excel导入失败原因
     *                  否则为未知异常导致导入失败
//     * @param <T>       对应类型
     * @param uploadService 初始化上傳記錄表
     */
    public static List<ExcelLineResult<AccountExcelModel>> read(MultipartFile file, Class<AccountExcelModel> pojoClass, Consumer<AccountExcelModel> consumer,
                                                                UploadRecordsRepository uploadService,
                                                                AccountRepository accountRepository, String app) {
        return read(file, pojoClass, consumer, 1, uploadService, accountRepository, app);
    }

    /**
     * 导入
     *
     * @param file            文件
     * @param pojoClass       实体类
     * @param consumer        消费数据, 执行SQL逻辑或其他逻辑等等,
     *                        如果抛出LyException异常, 则异常message将作为Excel导入失败原因
     *                        否则为未知异常导致导入失败
     * @param titleLineNumber 标题所在行, 从1开始
//     * @param <T>             对应类型
     * @param uploadService 初始化上傳記錄表
     */
    public static List<ExcelLineResult<AccountExcelModel>> read(MultipartFile file,
                                                                Class<AccountExcelModel>  pojoClass,
                                                                Consumer<AccountExcelModel> consumer,
                                                                Integer titleLineNumber,
                                                                UploadRecordsRepository uploadService, AccountRepository accountRepository,
                                                                String app) {
        List<ExcelLineResult<AccountExcelModel>> resultList;
        AccountExcelListener listener = new AccountExcelListener(consumer, uploadService, file.getOriginalFilename(), accountRepository, app);
        try {

            List<ReadSheet> readSheets = EasyExcel.read(file.getInputStream()).build().excelExecutor().sheetList();
            if (readSheets.size() > 1) throw new BusinessException("请合并sheet页后操作");
            InputStream inputStream = file.getInputStream();
            EasyExcel.read(inputStream, pojoClass, listener).headRowNumber(titleLineNumber).sheet().doRead();
            resultList = listener.getExcelLineResultList();
            boolean allSuccess = resultList.stream()
                    .allMatch(it -> it.getViolationMsg().isEmpty() && StringUtils.isEmpty(it.getBizError()));
            if (allSuccess) {
                if (resultList.isEmpty()) {
                    log.info("读取excel数据为空");
                    listener.uploadFailedFinish();
                    return resultList;
                }
                log.info("Excel 数据已全部导入: {}", resultList);
                listener.uploadFinish();
                // 文件上传完成消息通知（成功）
                return resultList;
            }
            log.error("Excel校验失败, 读取结果: {}", resultList);
            listener.uploadFailedFinish();
        } catch (Exception e) {
            log.error("文件读取失败, e:{}", e);
            listener.uploadFailedFinish();
            throw new BusinessException(e.getMessage());
        }
        return resultList;
    }

    public static <T> void writeWithPic(HttpServletResponse response, String filename, String sheetName, Class<T> head, List<T> data) throws IOException {
        response.addHeader("Content-Disposition", "attachment;filename=" + URLEncoder.encode(filename, StandardCharsets.UTF_8.name()));
        response.setContentType("application/vnd.ms-excel;charset=UTF-8");
        ((ExcelWriterBuilder)((ExcelWriterBuilder)EasyExcel.write(response.getOutputStream(), head)
                .autoCloseStream(false).registerWriteHandler(new LongestMatchColumnWidthStyleStrategy()))
                .registerConverter(new LongStringConverter()))
                .sheet(sheetName)
                .doWrite(data);
    }

    /**
     * 不验证表头的Excel读取方法
     */
    public static <T> List<ExcelLineResult<T>> readWithoutHeaderValidation(MultipartFile file, Class<T> clazz,
                                                                           Consumer<T> handler, UploadRecordsRepository uploadMangerService,
                                                                           AccountRepository accountRepository, String applicationName) {
        try {
            // 创建一个不强制要求表头匹配的读取配置
            List<T> dataList = EasyExcel.read(file.getInputStream())
                    .head(clazz)
                    .autoTrim(true)  // 自动去除空格
                    .doReadAllSync(); // 同步读取所有数据

            List<ExcelLineResult<T>> results = new ArrayList<>();

            for (int i = 0; i < dataList.size(); i++) {
                T data = dataList.get(i);
                ExcelLineResult<T> result = new ExcelLineResult<>();
                result.setTarget(data);
                result.setState(true);  // 默认设置为成功状态
                results.add(result);
            }

            return results;
        } catch (IOException e) {
            log.error("读取Excel文件失败", e);
            return null;
        }
    }

}
