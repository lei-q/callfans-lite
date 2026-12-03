package cn.callfans.social.api.config.server.listener;

import cn.callfans.social.api.config.api.dto.upload.UploadRecordsDTO;
import cn.callfans.social.api.config.server.listener.excel.model.AccountExcelModel;
import cn.callfans.social.api.config.api.enums.AppTypeEnum;
import cn.callfans.social.api.config.api.enums.UploadState;
import cn.callfans.social.api.config.server.listener.excel.model.ExcelLineResult;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.UploadRecordsRepository;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.server.listener.validator.ExcelImportValid;
import cn.hutool.core.date.DatePattern;
import cn.hutool.core.date.DateUtil;
import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.context.AnalysisContext;
import com.alibaba.excel.metadata.data.ReadCellData;
import com.alibaba.excel.read.listener.ReadListener;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.Getter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.*;
import java.util.function.Consumer;

/**
 * @描述：用于解析Excel内容, 收集解析数据
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月10日 16:47
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class AccountExcelListener implements ReadListener<AccountExcelModel> {

    private static final Logger log = LoggerFactory.getLogger(AccountExcelListener.class);

    @Getter
    private final List<ExcelLineResult<AccountExcelModel>> excelLineResultList = new ArrayList<>();

    /**
     * 业务处理, 入库, 解析等
     */
    private final Consumer<AccountExcelModel> consumer;

    private final UploadRecordsRepository uploadService;

    private final UploadRecordsDTO dto;

    private final AccountRepository accountRepository;

    @Getter
    private final String failFileName;

    private final String app;

    @Getter
    private boolean isHeads = true;

    public AccountExcelListener(Consumer<AccountExcelModel> consumer, UploadRecordsRepository uploadService, String filename, AccountRepository accountRepository, String app) {
        this.consumer = consumer;
        this.uploadService = uploadService;
        this.dto = this.uploadService.init(filename);
        this.failFileName = "fail_account_"+ DateUtil.format(new Date(), DatePattern.PURE_DATETIME_MS_PATTERN) +".xlsx";
        this.accountRepository = accountRepository;
        this.app = app;
    }

    /**
     * 每次读取, 记录读取信息
     */
    @Override
    public void invoke(AccountExcelModel t, AnalysisContext analysisContext) {
        if (log.isDebugEnabled()) {
            log.debug("读取到数据: {}", t);
        }
        t.setAppType(this.app);
        List<Account> accounts = null;
        if (!this.app.equals(AppTypeEnum.YOUTUBE.name())) {
            accounts = accountRepository.getService().list(new LambdaQueryWrapper<Account>()
                    .eq(Account::getAppAccount, t.getAccount())
                    .eq(Account::getEmailAddr, t.getEmailAddr())
                    .eq(Account::getAppName, t.getAppType()));
        } else {
            accounts = accountRepository.getService().list(new LambdaQueryWrapper<Account>()
                    .eq(Account::getEmailAddr, t.getEmailAddr())
                    .eq(Account::getAppName, t.getAppType()));
        }
        if (!Objects.isNull(accounts) && !accounts.isEmpty()) {
            log.info("当前账号已存在：{}，db:[{}]", t.getAccount(), JSON.toJSON(accounts));
            ExcelLineResult build = ExcelLineResult.builder().bizError("发现重复数据，已忽略").target(t).state(Boolean.FALSE).build();
            excelLineResultList.add(build);
            return;
        }
        excelLineResultList.add(this.checkRepeat(analysisContext, t));
    }

    /**
     * 判断重复数据
     * @param analysisContext
     * @param t
     * @return
     */
    private ExcelLineResult<AccountExcelModel> checkRepeat(AnalysisContext analysisContext, AccountExcelModel t) {
        if (!excelLineResultList.isEmpty()) {
            for (ExcelLineResult<AccountExcelModel> model : excelLineResultList) {
                AccountExcelModel target = model.getTarget();
                if (t.getAppType().equals(AppTypeEnum.YOUTUBE.name())) {
                    if (null != target.getEmailAddr() && target.getEmailAddr().equals(t.getEmailAddr())) {
                        log.info("youtube 发现重复数据 已有数据 ：{}，重复数据：{}", JSON.toJSONString(target), JSON.toJSON(t));
                        return createExcelLineResult(analysisContext, t, model);
                    }
                } else {
                    if (null != t.getAccount() && null != target.getAccount()) {
                        if (target.getAccount().equals(t.getAccount()) && target.getAppType().equals(t.getAppType())) {
                            log.info("{} 发现重复数据 已有数据 ：{}，重复数据：{}", t.getAppType(), JSON.toJSONString(target), JSON.toJSON(t));
                            return createExcelLineResult(analysisContext, t, model);
                        }
                    }
                }
            }
        }
        return ExcelLineResult.<AccountExcelModel>builder().rowIndex(analysisContext.readRowHolder().getRowIndex())
                .target(t).state(Boolean.TRUE)
                .build();
    }

    /**
     * 记录重复行信息
     * @param analysisContext
     * @param t
     * @param model
     * @return
     */
    private ExcelLineResult<AccountExcelModel> createExcelLineResult(AnalysisContext analysisContext, AccountExcelModel t,
                                                                                   ExcelLineResult<AccountExcelModel> model) {
        ExcelLineResult.ExcelLineResultBuilder<AccountExcelModel> builder = ExcelLineResult.<AccountExcelModel>builder()
                .rowIndex(analysisContext.readRowHolder().getRowIndex())
                .target(t);
        if (!model.getState()) {
            return builder.bizError(model.getBizError()).violationMsg(model.getViolationMsg()).build();
        }
        return ExcelLineResult.<AccountExcelModel>builder()
                .rowIndex(analysisContext.readRowHolder().getRowIndex())
                .target(t).bizError("重复数据，重复行编号："+ model.getRowIndex() + 1)
                .build();
    }

    /**
     * 重写invokeHeadMap方法，获去表头，如果有需要获取第一行表头就重写这个方法，不需要则不需要重写
     *
     * @param headMap Excel每行解析的数据为Map<Integer, String>类型，Integer是Excel的列索引,String为Excel的单元格值
     * @param context context能获取一些东西，比如context.readRowHolder().getRowIndex()为Excel的行索引，表头的行索引为0，0之后的都解析成数据
     */
    @Override
    public void invokeHead(Map<Integer, ReadCellData<?>> headMap, AnalysisContext context) {
        if (this.isHeads) {
            List<String> heads = new ArrayList<>();
            for (Integer i : headMap.keySet()) {
                ReadCellData<?> readCellData = headMap.get(i);
                heads.add(readCellData.getStringValue());
            }
            this.isHeads = isHead(heads, AccountExcelModel.class);
            ReadListener.super.invokeHead(headMap, context);
        }
    }



    /**
     * 检验表头
     * @param headList
     * @param clazz
     * @return
     */
    private boolean isHead(List<String> headList, Class<?> clazz) {
        Field[] declaredFields = clazz.getDeclaredFields();

        for (Field declaredField : declaredFields) {
            boolean annotationPresent = declaredField.isAnnotationPresent(ExcelProperty.class);
            if (annotationPresent) {
                String value = declaredField.getAnnotation(ExcelProperty.class).value()[0];
                if (!headList.contains(value)) {
                    throw new BusinessException("表头不一致，文件格式不一致");
                }
            }
        }
        return true;
    }


    /**
     * 读取完毕后执行校验
     */
    @Override
    public void doAfterAllAnalysed(AnalysisContext analysisContext) {
        if (excelLineResultList.isEmpty()) {
            return;
        }
        excelLineResultList.forEach(it -> {
            AccountExcelModel model = it.getTarget();
            ExcelImportValid.validate(model, model.getAppType());
            // 校验不通过, 不必执行业务逻辑
            try {
                consumer.accept(it.getTarget());
            } catch (RuntimeException e) {
                log.error("解析数据失败: {}, 异常信息: {}", it, e.getMessage());
                it.setBizError(e.getMessage());
            } catch (Exception e) {
                log.error("解析数据失败", e);
                it.setBizError("未知异常");
            }
        });

    }

    /**
     * 更新上传记录结果
     */
    public void uploadFinish() {
        this.dto.setUpdateState(UploadState.SUCCESSFUL.name());
        this.uploadService.finish(this.dto);
    }
    /**
     * 更新上传记录结果
     */
    public void uploadFailedFinish() {
        this.dto.setUpdateState(UploadState.FAILED.name());
        this.dto.setFailedFile(this.getFailFileName());
        this.uploadService.finish(this.dto);
    }
    /**
     * 更新上传记录结果
     */
    public void uploadFailedFinishNull() {
        this.dto.setUpdateState(UploadState.FAILED.name());
        this.uploadService.finish(this.dto);
    }
}
