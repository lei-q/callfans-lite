package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.api.dto.forest.body.StopJobBody;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.social.api.config.api.dto.account.AccountInfoPageDto;
import cn.callfans.social.api.config.api.dto.account.AccountInfoSyncCancelDTO;
import cn.callfans.social.api.config.api.dto.task.SystemTaskMessageDTO;
import cn.callfans.social.api.config.api.vo.AccountInfoVO;
import cn.callfans.framework.aspectj.DataScopeAspect;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.AccountInfo;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.server.mapper.AccountInfoMapper;
import cn.callfans.social.api.config.api.service.IAccountInfoService;
import cn.callfans.social.api.config.api.service.IApplicationManagementService;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@DS(DB.CS)

@Slf4j
public class AccountInfoServiceImpl extends ServiceImpl<AccountInfoMapper, AccountInfo> implements IAccountInfoService {

    @Resource
    private IApplicationManagementService applicationManagementService;
    @Resource
    private IDynamicFormService dynamicFormService;
    @Resource
    private RpaClient rpaClient;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private MessageSource messageSource; // 添加国际化消息源

    // 一级缓存 key
    private static final String ONE_CACHE_KEY = "task" + StrUtil.C_SLASH;

    // 二级缓存 key
    private static final String TWO_CACHE_KEY = "toDoTask" + StrUtil.C_SLASH;

    /**
     * 构建查询条件
     *
     * @param accountInfoPageDto    查询条件
     * @param dynamicForm
     * @param applicationManagement
     * @return queryWrapper
     */
    private QueryWrapper<AccountInfo> queryWrapper(AccountInfoPageDto accountInfoPageDto, DynamicForm dynamicForm, ApplicationManagement applicationManagement) {
        // 时间范围取值
        List<LocalDateTime> executionTimeRange = accountInfoPageDto.getExecutionTimeRange();
        if (EmptyUtil.isNotNullOrEmpty(executionTimeRange)) {
            accountInfoPageDto.setStartTime(executionTimeRange.get(0));
            accountInfoPageDto.setEndTime(executionTimeRange.get(1));
        }
        QueryWrapper<AccountInfo> queryWrapper = new QueryWrapper<>();
        queryWrapper.lambda()
                // 状态
                .eq(EmptyUtil.isNotNullOrEmpty(accountInfoPageDto.getTaskStatus()), AccountInfo::getTaskStatus, accountInfoPageDto.getTaskStatus())
                .and(EmptyUtil.isNotNullOrEmpty(accountInfoPageDto.getDeviceIp()),
                        // 设备ip
                        item -> item.like(AccountInfo::getDeviceIp, accountInfoPageDto.getDeviceIp())
                                // 设备别名
                                .or().like(AccountInfo::getDeviceAliases, accountInfoPageDto.getDeviceIp())
                                // 设备编号
                                .or().like(AccountInfo::getDeviceNum, accountInfoPageDto.getDeviceIp()))
                // 任务名称
                .like(EmptyUtil.isNotNullOrEmpty(accountInfoPageDto.getTitle()), AccountInfo::getTitle, accountInfoPageDto.getTitle())
                // 时间范围
                .between(EmptyUtil.isNotNullOrEmpty(accountInfoPageDto.getStartTime()), AccountInfo::getStartTime, accountInfoPageDto.getStartTime(), accountInfoPageDto.getEndTime())
                // 批次
                .like(EmptyUtil.isNotNullOrEmpty(accountInfoPageDto.getBatches()), AccountInfo::getBatches, accountInfoPageDto.getBatches())
                // 任务类型
                .eq(EmptyUtil.isNotNullOrEmpty(dynamicForm), AccountInfo::getTaskType, dynamicForm.getProgramName())
                // 应用
                .eq(EmptyUtil.isNotNullOrEmpty(applicationManagement), AccountInfo::getApplicationType, applicationManagement.getApplicationName())
                // 按创建时间降序
                .orderByDesc(AccountInfo::getCreateTime)
                .orderByDesc(AccountInfo::getId);
        return queryWrapper;
    }

    /**
     * 账号信息同步分页查询
     *
     * @param accountInfoPageDto 分页查询参数
     * @return 结果
     */
    @Override
    public Page<AccountInfoVO> findPage(AccountInfoPageDto accountInfoPageDto) {
        Map<String, String> params = (Map<String, String>) ReflectUtil.getFieldValue(accountInfoPageDto, DataScopeAspect.PARAMS);
        if (CollUtil.isEmpty(params)) {
            params = new HashMap<>();
        }
        // 查询应用信息
        ApplicationManagement applicationManagement = applicationManagementService.getById(accountInfoPageDto.getAppId());
        if (EmptyUtil.isNullOrEmpty(applicationManagement)) {
            // 使用国际化异常消息
            String message = messageSource.getMessage("application.not.exists",
                    null, "应用不存在",LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        DynamicForm dynamicForm = dynamicFormService.getById(accountInfoPageDto.getProgramId());
        if (EmptyUtil.isNullOrEmpty(dynamicForm)) {
            // 使用国际化异常消息
            String message = messageSource.getMessage("application.function.not.exists",
                    null, "应用功能不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 构建分页对象
        Page<AccountInfo> accountInfoPage = new Page<>(accountInfoPageDto.getCurrent(), accountInfoPageDto.getSize());

        // 构建查询条件
        QueryWrapper<AccountInfo> accountInfoQueryWrapper = queryWrapper(accountInfoPageDto, dynamicForm, applicationManagement);
        accountInfoQueryWrapper.apply(CollUtil.isNotEmpty(params), params.get(DataScopeAspect.DATA_SCOPE));

        // 执行分页
        Page<AccountInfo> page = this.page(accountInfoPage, accountInfoQueryWrapper);

        // 转换vo
        Page<AccountInfoVO> resultPage = (Page<AccountInfoVO>) page.convert(accountInfo -> BeanUtil.toBean(accountInfo, AccountInfoVO.class));

        // 设置记录 返回
        return resultPage;
    }

    /**
     * 删除账号信息
     *
     * @param ids 账号id集合
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteAccountInfo(List<String> ids) {
        // 查询账号信息
        List<AccountInfo> accountInfos = this.listByIds(ids);
        if (EmptyUtil.isNullOrEmpty(accountInfos)) {
            String message = messageSource.getMessage("account.info.not.exists",
                    null, "账号信息不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 校验执行中的任务状态不可删除
        accountInfos.forEach(accountInfo -> {
            if (accountInfo.getTaskStatus().equals(TaskStatusEnum.IN_EXECUTION)) {
                // 使用国际化异常消息
                String message = messageSource.getMessage("sync.task.executing.cannot.delete",
                        null, "信息同步任务记录正在执行中，不能删除", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        });

        // 对”待执行“、”成功“、”失败“，取消的状态进行删除
        if (accountInfos.stream().allMatch(accountInfo -> accountInfo.getTaskStatus().equals(TaskStatusEnum.BE_EXECUTED) ||
                accountInfo.getTaskStatus().equals(TaskStatusEnum.SUCCESS) ||
                accountInfo.getTaskStatus().equals(TaskStatusEnum.FAIL) || accountInfo.getTaskStatus().equals(TaskStatusEnum.CANCEL))) {
            this.removeBatchByIds(ids);
        }
    }

    @Override
    public void cancelTask(AccountInfoSyncCancelDTO accountInfoSyncCancelDTO) {
        // 根据id查询评论任务
        AccountInfo accountInfo = this.getById(accountInfoSyncCancelDTO.getId());
        if (EmptyUtil.isNullOrEmpty(accountInfo)) {
            // 使用国际化异常消息
            Locale currentLocale = LocaleContextHolder.getLocale();
            String message = messageSource.getMessage("task.not.exists",
                    null, "该任务不存在", currentLocale);
            throw new BusinessException(message);
        }
        if (accountInfo.getTaskStatus().equals(TaskStatusEnum.IN_EXECUTION)) {
            if (EmptyUtil.isNullOrEmpty(accountInfo.getJobId())) {
                // 使用国际化异常消息
                String message = messageSource.getMessage("current.task.not.running",
                        null, "当前任务未运行，或已中断", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            // 删除一级缓存
            redisTemplate.delete(ONE_CACHE_KEY + accountInfo.getDeviceIp());
            // 调用接口取消任务
            RunProcessVo runProcessVo = rpaClient.cancelJob(new StopJobBody(accountInfo.getJobId()));
            if (!runProcessVo.getSuccess()) {
                // 使用国际化异常消息，传入原始错误信息作为参数
                Locale currentLocale = LocaleContextHolder.getLocale();
                String message = messageSource.getMessage("rpa.operation.failed",
                        new Object[]{runProcessVo.getMsg()}, runProcessVo.getMsg(),
                        currentLocale);
                throw new BusinessException(message);
            }
        } else {
            // 队列中的任务取消 删除二级缓存 取消任务
            SystemTaskMessageDTO taskMessage = (SystemTaskMessageDTO) redisTemplate.opsForList().index(TWO_CACHE_KEY + accountInfo.getDeviceIp(), 0);
            if (EmptyUtil.isNotNullOrEmpty(taskMessage) && taskMessage.getAccountInfo().getId().toString().equals(accountInfoSyncCancelDTO.getId())) {
                redisTemplate.opsForList().remove(TWO_CACHE_KEY + accountInfo.getDeviceIp(), 0, taskMessage);
            }
            accountInfo.setEndTime(LocalDateTime.now());
        }
        // 设置任务状态为取消
        accountInfo.setTaskStatus(TaskStatusEnum.CANCEL);
        // 更新
        this.updateById(accountInfo);
    }
}
