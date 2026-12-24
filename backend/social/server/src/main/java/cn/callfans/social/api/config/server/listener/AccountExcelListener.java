package cn.callfans.social.api.config.server.listener;

import cn.callfans.social.api.config.api.annotation.ExcelOptionalColumn;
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
import cn.hutool.extra.spring.SpringUtil;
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
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;

import java.lang.reflect.Field;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * @描述：用于解析Excel内容, 收集解析数据
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月10日 16:47
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class AccountExcelListener implements ReadListener<AccountExcelModel> {

    private static final Logger log = LoggerFactory.getLogger(AccountExcelListener.class);

    /**
     * 表头校验失败提示。调用方（导入接口）据此区分「模板不对」与「文件解析异常」，
     * 模板不对必须直接报错，不能退化成按列下标宽松读取，否则缺列会静默错位。
     */
    public static final String HEAD_MISMATCH_MESSAGE = "表头不一致，文件格式不一致";

    /**
     * 字段名 -> 表头国际化键。模板下载时表头按当前语言翻译（见 UploadRecordsController#getLocalizedAccountHead），
     * 导入校验必须同时接受「注解中文值」和「当前语言的翻译值」，否则 en_US/zh_TW 等本地化模板会被误判为格式错误。
     */
    private static final Map<String, String> HEADER_I18N_KEYS = Map.of(
            "account", "excel.header.account.username",
            "accountPasswd", "excel.header.account.password",
            "emailAddr", "excel.header.account.email",
            "emailPasswd", "excel.header.account.email.password",
            "twiceCheck", "excel.header.account.two.factor.auth",
            "deviceIp", "excel.header.account.device.ip");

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
     * 检验表头：标注 {@link ExcelOptionalColumn} 的列允许缺失（模板末尾追加的新列），其余列必须存在。
     * @param headList
     * @param clazz
     * @return
     */
    static boolean isHead(List<String> headList, Class<?> clazz) {
        return isHead(headList, clazz, AccountExcelListener::localizeHeader);
    }

    /**
     * @param localizer 国际化键 -> 当前语言的表头，返回 null 表示无翻译（只认注解值）
     */
    static boolean isHead(List<String> headList, Class<?> clazz, Function<String, String> localizer) {
        Field[] declaredFields = clazz.getDeclaredFields();

        for (Field declaredField : declaredFields) {
            boolean annotationPresent = declaredField.isAnnotationPresent(ExcelProperty.class);
            // 可选列(模板末尾追加的新列)允许缺失, 老模板文件仍可导入
            if (annotationPresent && !declaredField.isAnnotationPresent(ExcelOptionalColumn.class)) {
                Set<String> accepted = acceptedHeaders(declaredField, localizer);
                if (headList.stream().noneMatch(accepted::contains)) {
                    throw new BusinessException(HEAD_MISMATCH_MESSAGE);
                }
            }
        }
        return true;
    }

    /**
     * 该列可接受的表头名：注解中文值 + 当前语言的翻译值。
     */
    private static Set<String> acceptedHeaders(Field field, Function<String, String> localizer) {
        Set<String> accepted = new HashSet<>();
        accepted.add(field.getAnnotation(ExcelProperty.class).value()[0]);
        String key = HEADER_I18N_KEYS.get(field.getName());
        if (key != null) {
            String localized = localizer.apply(key);
            if (localized != null) {
                accepted.add(localized);
            }
        }
        return accepted;
    }

    /**
     * 判断异常链上是否有「表头不一致」。
     * <p>
     * EasyExcel 会把监听器抛出的异常包进 {@code ExcelAnalysisException}，而 {@code ExcelUtil#read}
     * 只透传 {@code e.getMessage()}（可能为 null），所以必须遍历 cause 链，否则表头错误会被当成
     * 普通解析异常，进而退化成按列下标宽松读取，缺列时静默错位。
     */
    public static boolean isHeaderMismatch(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (HEAD_MISMATCH_MESSAGE.equals(t.getMessage())) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    /**
     * 无 Spring 上下文（单测）或缺少该语言翻译时返回 null，退化为只认注解值。
     */
    private static String localizeHeader(String key) {
        try {
            return SpringUtil.getBean(MessageSource.class).getMessage(key, null, LocaleContextHolder.getLocale());
        } catch (Exception ignored) {
            return null;
        }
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
