package cn.callfans.social.api.config.server.impl;


import cn.callfans.commons.config.DB;
import cn.callfans.commons.core.domain.ResultResponse;
import cn.callfans.commons.core.domain.entity.SysMenu;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationDTO;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationManagementAddOrUpdateDTO;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationManagementDTO;
import cn.callfans.social.api.config.api.dto.forest.body.MenuBody;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.AppAreaEnum;
import cn.callfans.social.api.config.api.enums.ProjectBusinessEnum;
import cn.callfans.social.api.config.api.enums.ScriptPriorityEnum;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.service.IApplicationManagementService;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.callfans.social.api.config.api.vo.app.ApplicationManagementVO;
import cn.callfans.social.api.config.api.vo.app.ApplicationTypeVO;
import cn.callfans.social.api.config.api.vo.app.appInfoVO;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.RespResultVo;
import cn.callfans.social.api.config.server.mapper.ApplicationManagementMapper;
import cn.callfans.commons.local.ISysMenuService;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.net.NetUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.gy.android.cmd.*;
import com.gy.android.cmdexec.ExecResult;
import com.gy.android.cmdexec.local.ExecLocal;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

@Service
@DS(DB.CS)

@Slf4j
public class ApplicationManagementServiceImpl extends ServiceImpl<ApplicationManagementMapper, ApplicationManagement> implements IApplicationManagementService {

    @Resource
    private RpaClient rpaClient;

    @Resource
    private IDynamicFormService dynamicFormService;
    @Resource
    private AccountRepository accountRepository;

    @Resource
    private MessageSource messageSource;

    enum MenuType {
        ACCOUNT("Account", 2026L),
        TASK("Task", 2043L),

        ;
        private String name;
        private Long id;

        MenuType(String name, Long id) {
            this.name = name;
            this.id = id;
        }
    }

    @Value("${image}")
    private String DEFAULT_IMAGE;

    @Resource
    private ISysMenuService sysMenuService;

    private static final String INFORMATION_SYNC = "信息同步";

    private static final String INFORMATION_UPDATE = "信息修改";

    @Value("${callfans.package.claw.path:/opt/apk/callclaw.apk}")
    private String callfansApkPath;


    /**
     * 构建查询条件
     *
     * @param applicationManagementDTO 查询条件
     * @return 查询条件
     */
    private QueryWrapper<ApplicationManagement> queryWrapper(ApplicationManagementDTO applicationManagementDTO) {
        QueryWrapper<ApplicationManagement> queryWrapper = new QueryWrapper<>();
        queryWrapper.lambda()
                // 应用名称
                .like(EmptyUtil.isNotNullOrEmpty(applicationManagementDTO.getApplicationName()), ApplicationManagement::getApplicationName, applicationManagementDTO.getApplicationName())
                // 应用状态
                .eq(EmptyUtil.isNotNullOrEmpty(applicationManagementDTO.getApplicationStatus()), ApplicationManagement::getApplicationStatus, applicationManagementDTO.getApplicationStatus())
                // 根据创建时间倒序
                .orderByDesc(ApplicationManagement::getCreateTime);
        return queryWrapper;
    }

    /**
     * 保存
     *
     * @param applicationManagementAddOrUpdateDTO 保存条件
     */
    @Override
//    @Transactional(rollbackFor = Exception.class)
    public void save(ApplicationManagementAddOrUpdateDTO applicationManagementAddOrUpdateDTO, HttpServletRequest request) {

        // 校验应用名称不能重复
        if (EmptyUtil.isNotNullOrEmpty(applicationManagementAddOrUpdateDTO.getId())) {
            ApplicationManagement applicationManagement = this.getById(applicationManagementAddOrUpdateDTO.getId());
            if (EmptyUtil.isNullOrEmpty(applicationManagement)) {
                String message = messageSource.getMessage("application.not.exists",
                        null, "应用不存在", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        }

        // 校验应用名称不能重复
        List<ApplicationManagement> applicationManagements = this.list(new QueryWrapper<ApplicationManagement>().lambda().eq(ApplicationManagement::getApplicationName, applicationManagementAddOrUpdateDTO.getApplicationName()));
        if (EmptyUtil.isNotNullOrEmpty(applicationManagements)) {
            String message = messageSource.getMessage("application.name.duplicate",
                    null, "应用名称重复", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        ApplicationManagement applicationManagement = BeanUtil.toBean(applicationManagementAddOrUpdateDTO, ApplicationManagement.class);

        // 如果 orderNum 为空，设置为一个默认值
        if (EmptyUtil.isNullOrEmpty(applicationManagement.getOrderNum())) {
            applicationManagement.setOrderNum(20);
        }
        if (StrUtil.isNotBlank(applicationManagementAddOrUpdateDTO.getAppArea())) {
            applicationManagement.setAppArea(AppAreaEnum.normalize(applicationManagementAddOrUpdateDTO.getAppArea()));
        }
        // 保存到数据库
        boolean result = this.saveOrUpdate(applicationManagement);
        if (!result) {
            String message = messageSource.getMessage("application.save.failed",
                    null, "保存失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 获取用户提供的应用功能
        List<DynamicForm> dynamicForms = dynamicFormService.listByIds(applicationManagementAddOrUpdateDTO.getProgramIds());
        if (EmptyUtil.isNullOrEmpty(dynamicForms)) {
            String message = messageSource.getMessage("application.function.not.exists",
                    null, "应用功能不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 定义不允许的应用功能名称
        Set<String> disallowedProgramNames = Set.of(INFORMATION_UPDATE, INFORMATION_SYNC);

        dynamicForms.forEach(resultDynamicForm -> {
            if (disallowedProgramNames.contains(resultDynamicForm.getProgramName())) {
                String message = messageSource.getMessage("application.function.system.default",
                        new Object[]{resultDynamicForm.getProgramName()},
                        "应用功能 " + resultDynamicForm.getProgramName() + " 为系统默认添加",
                        LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        });

        // 创建默认的应用功能
        List<DynamicForm> defaultDynamicForms = Arrays.asList(
                DynamicForm.builder()
                        .programName(INFORMATION_SYNC)
                        .applicationManagementId(applicationManagement.getId().toString())
                        .scriptId(null)
                        .logoPath(DEFAULT_IMAGE)
                        .systemConfig(1)
                        .form(null)
                        .extendedColumn(null)
                        .build(),
                DynamicForm.builder()
                        .programName(INFORMATION_UPDATE)
                        .applicationManagementId(applicationManagement.getId().toString())
                        .scriptId(null)
                        .logoPath(DEFAULT_IMAGE)
                        .systemConfig(1)
                        .form(null)
                        .extendedColumn(null)
                        .build()
        );


        // 合并默认应用功能和用户提供的应用功能
        List<DynamicForm> allDynamicForms = new ArrayList<>(defaultDynamicForms);
        allDynamicForms.addAll(dynamicForms);

        List<String> programNames = allDynamicForms.stream().map(DynamicForm::getProgramName).toList();
        // 检查应用功能名称是否重复
        long distinctCount = programNames.stream().distinct().count();
        if (distinctCount != programNames.size()) {
            String message = messageSource.getMessage("application.task.type.name.duplicate",
                    null, "任务类型名称不能重复", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 设置 applicationManagementId
        List<DynamicForm> dynamicFormList = allDynamicForms.stream().map(dynamicForm -> {
            dynamicForm.setApplicationManagementId(applicationManagement.getId().toString());
            return dynamicForm;
        }).toList();

        dynamicFormService.saveOrUpdateBatch(dynamicFormList);

        // 菜单统一由 OneCloud 配置：创建应用不再往本机写菜单
    }

    private static MenuBody buildMenuBody(MenuType menuType, ApplicationManagement applicationManagement) {
        MenuBody menuBody = new MenuBody();
        menuBody.setMenuName(applicationManagement.getApplicationName());
        menuBody.setAppId(4L);
        menuBody.setOriginId(applicationManagement.getId());
        menuBody.setMenuType("C");
        menuBody.setOrderNum(applicationManagement.getOrderNum());
        // 设置账号管理父id
        menuBody.setParentId(menuType.id);
        // 设置状态
        menuBody.setStatus(applicationManagement.getApplicationStatus().toString());
        // 设置路由地址
        menuBody.setPath(StrUtil.format("/{}/{}", menuType.name, applicationManagement.getId()));
        // 设置组件
        menuBody.setComponent("/".concat(menuType.name));
        // 设置权限标识
        menuBody.setPerms(StrUtil.format("{}:{}", menuType.name.toLowerCase(), applicationManagement.getId()));
        // 设置菜单logo
        menuBody.setLogoPath(applicationManagement.getLogoPath());
        return menuBody;
    }

    private String getToken(HttpServletRequest request) {
        // 优先从请求头中获取Token
        String token = request.getHeader("Authorization");
        if (token != null && !token.isEmpty()) {
            return token;
        }
        return null;
    }

    /**
     * 批量删除
     *
     * @param checkIds 批量删除id集合
     */
    @Override
//    @Transactional(rollbackFor = Exception.class)
    public void delete(List<Long> checkIds, HttpServletRequest request) {
        try {
            if (EmptyUtil.isNullOrEmpty(checkIds)) {
                String message = messageSource.getMessage("id.collection.empty",
                        null, "ID集合不能为空", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            // 查询所有应用管理信息
            List<ApplicationManagement> applicationManagements = listByIds(checkIds);
            if (EmptyUtil.isNullOrEmpty(applicationManagements)) {
                String message = messageSource.getMessage("part.application.info.not.exists",
                        null, "部分应用信息不存在", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            // 查询所有相关联的应用功能
            List<DynamicForm> dynamicForms = dynamicFormService.list(
                    new LambdaQueryWrapper<DynamicForm>()
                            .in(DynamicForm::getApplicationManagementId, checkIds));
            // 删除应用管理
            this.removeByIds(checkIds);
            // 删除应用功能
            dynamicFormService.removeBatchByIds(dynamicForms);
            // 删除应用下账号
            accountRepository.getService().remove(Wrappers.lambdaQuery(Account.class).in(Account::getAppId, checkIds));
        } catch (Exception e) {
            log.error("删除应用管理: {}", e.getMessage());
            String message = messageSource.getMessage("delete.application.failed",
                    null, "删除应用失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

    }

    /**
     * 更新应用管理
     *
     * @param applicationManagementAddOrUpdateDTO 更新条件
     */
    @Override
//    @Transactional(rollbackFor = Exception.class)
    public void update(ApplicationManagementAddOrUpdateDTO applicationManagementAddOrUpdateDTO, HttpServletRequest request) {
        ApplicationManagement applicationManagement = getById(applicationManagementAddOrUpdateDTO.getId());

        if (EmptyUtil.isNullOrEmpty(applicationManagement)) {
            String message = messageSource.getMessage("application.not.exists",
                    null, "应用不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 校验应用名称唯一
        List<ApplicationManagement> applicationManagements = list(
                new LambdaQueryWrapper<ApplicationManagement>()
                        .ne(ApplicationManagement::getId, Long.valueOf(applicationManagementAddOrUpdateDTO.getId()))
                        .eq(ApplicationManagement::getApplicationName, applicationManagementAddOrUpdateDTO.getApplicationName()));
        if (ObjectUtil.isNotEmpty(applicationManagements)) {
            String message = messageSource.getMessage("application.name.already.exists",
                    null, "应用名称已存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        ApplicationManagement app = BeanUtil.toBean(applicationManagementAddOrUpdateDTO, ApplicationManagement.class);

        if (EmptyUtil.isNullOrEmpty(app.getPackageName())) {
            app.setPackageName("");
        }

        if (StrUtil.isNotBlank(applicationManagementAddOrUpdateDTO.getAppArea())) {
            app.setAppArea(AppAreaEnum.normalize(applicationManagementAddOrUpdateDTO.getAppArea()));
        }

        if (EmptyUtil.isNullOrEmpty(app.getActivityName())) {
            app.setActivityName("");
        }

        // 根据应用id查询到所有的应用功能
        List<DynamicForm> programs = dynamicFormService.list(
                new LambdaQueryWrapper<DynamicForm>()
                        .eq(DynamicForm::getApplicationManagementId, applicationManagementAddOrUpdateDTO.getId()));

        // 查询传递的应用功能
        List<DynamicForm> dynamicForms = dynamicFormService.listByIds(applicationManagementAddOrUpdateDTO.getProgramIds());
        if (EmptyUtil.isNullOrEmpty(dynamicForms)) {
            String message = messageSource.getMessage("application.function.not.exists",
                    null, "应用功能不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 校验应用功能名称唯一，除自己之外的
        applicationManagementAddOrUpdateDTO.getProgramType().forEach(program -> {
            // 校验集合中是否有相同的名称
            dynamicForms.forEach(dynamicForm -> {
                if (!program.getId().equals(dynamicForm.getId()) && dynamicForm.getProgramName().equals(program.getProgramName())) {
                    String message = messageSource.getMessage("application.function.name.already.exists",
                            null, "应用功能名称已存在", LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }
            });
        });


        // 获取传递的应用功能ID集合
        Set<Long> dynamicFormIds = dynamicForms.stream()
                .map(DynamicForm::getId)
                .collect(Collectors.toSet());

        // 找出需要删除的应用功能
        List<DynamicForm> formsToDelete = programs.stream()
                .filter(program -> !dynamicFormIds.contains(program.getId()))
                .toList();

        // 删除不匹配的应用功能
        if (!EmptyUtil.isNullOrEmpty(formsToDelete)) {
            dynamicFormService.removeByIds(formsToDelete.stream().map(DynamicForm::getId).collect(Collectors.toList()));
        }

        // 更新传递的应用功能
        List<DynamicForm> dynamicFormList = dynamicForms.stream().map(dynamicForm -> {
            dynamicForm.setApplicationManagementId(applicationManagement.getId().toString());
            return dynamicForm;
        }).toList();
        dynamicFormService.saveOrUpdateBatch(dynamicFormList);

        this.updateById(app);

        // 发http请求修改菜单名称
        updateMenu(applicationManagementAddOrUpdateDTO.getApplicationStatus(), request, app);

    }

    /**
     * 查询应用
     *
     * @param applicationManagementDTO 查询条件
     * @return 结果
     */
    @Override
    public Page<ApplicationManagementVO> findPage(ApplicationManagementDTO applicationManagementDTO) {
        try {
            // 构建分页对象
            Page<ApplicationManagement> applicationManagementPage = new Page<>(applicationManagementDTO.getCurrent(), applicationManagementDTO.getSize());
            // 构建查询条件
            QueryWrapper<ApplicationManagement> queryWrapper = queryWrapper(applicationManagementDTO);
            // 执行分页查询
            Page<ApplicationManagement> page = page(applicationManagementPage, queryWrapper);
            if (EmptyUtil.isNullOrEmpty(page.getRecords())) {
                return new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
            }
            // 获取所有应用管理ID
            List<Long> applicationManagementIds = page.getRecords().stream()
                    .map(ApplicationManagement::getId)
                    .collect(Collectors.toList());
            // 查询应用功能表
            List<DynamicForm> dynamicForms = dynamicFormService.list(
                    new LambdaQueryWrapper<DynamicForm>()
                            .in(DynamicForm::getApplicationManagementId, applicationManagementIds));

            // 将 ApplicationManagement 转换为 ApplicationManagementVO
            List<ApplicationManagementVO> voList = page.getRecords().stream()
                    .map(applicationManagement -> {
                        ApplicationManagementVO applicationManagementVO = BeanUtil.toBean(applicationManagement, ApplicationManagementVO.class);
                        // 将应用功能名称设置到 VO 中
                        List<String> programNames = dynamicForms.stream()
                                .filter(df -> df.getApplicationManagementId().equals(applicationManagement.getId().toString()))
                                .map(DynamicForm::getProgramName)
                                .collect(Collectors.toList());
                        applicationManagementVO.setProgramName(String.join(";", programNames));
                        // 统一返回枚举编码，兼容未迁移的旧中文数据
                        applicationManagementVO.setAppArea(AppAreaEnum.normalize(applicationManagement.getAppArea()));

                        applicationManagementVO.setOrderNum(applicationManagement.getOrderNum());
                        return applicationManagementVO;
                    })
                    .sorted(Comparator.comparing(ApplicationManagementVO::getOrderNum)
                            .thenComparing(ApplicationManagementVO::getCreateTime))

                    .toList();

            // 创建新的 Page 对象
            Page<ApplicationManagementVO> voPage = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
            voPage.setRecords(voList);

            return voPage;

        } catch (Exception e) {
            log.error("查询应用失败: {}", e.getMessage(), e);
            String message = messageSource.getMessage("query.application.failed",
                    null, "查询应用失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 获取脚本
     */
    @Override
    public List<ResultResp> getScript() {
        try {
            LoginUser loginUser = SecurityUtils.getLoginUser();
            if (EmptyUtil.isNullOrEmpty(loginUser)) {
                String message = messageSource.getMessage("user.info.empty",
                        null, "用户信息为空", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            String token = loginUser.getToken();
            // 调用 http://10.0.3.223:8001/rpa/v1/processes/?limit=10&offset=0
            ResultResponse<RespResultVo> response = rpaClient.getProcess(token);
            List<ResultResp> resultList = new ArrayList<>();
            if (response == null || response.getResults() == null) {
                log.warn("获取脚本清单：脚本服务返回为空，按无脚本处理");
                return resultList;
            }
            log.info("获取应用信息: {}", response.getResults());
            // 将脚本id和名称存入ResultResp对象并添加到结果集中
            response.getResults().stream()
                    .filter(respResultVo -> "latest".equals(respResultVo.getVersion()))
                    .forEach(respResultVo -> {
                        ResultResp resultResp = new ResultResp();
                        resultResp.setId(respResultVo.getId());
                        resultResp.setName(respResultVo.getName());
                        resultList.add(resultResp);
                    });
            return resultList;
        } catch (BusinessException e) {
            log.error("获取脚本: {}", e.getMessage());
            String message = messageSource.getMessage("get.script.failed",
                    null, "获取脚本失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 更新状态
     *
     * @param id id
     */
    @Override
    public void updateStatus(Long id, Integer status, HttpServletRequest request) {

        ApplicationManagement applicationManagement = getById(id);
        if (EmptyUtil.isNullOrEmpty(applicationManagement)) {
            String message = messageSource.getMessage("application.info.empty",
                    null, "应用信息为空", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 查询应用功能表
        List<DynamicForm> dynamicForms = dynamicFormService.list(new LambdaQueryWrapper<DynamicForm>().eq(DynamicForm::getApplicationManagementId, id));
        if (EmptyUtil.isNullOrEmpty(dynamicForms)) {
            String message = messageSource.getMessage("application.function.empty",
                    null, "应用功能不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
//        // 校验form 和 Column
//        if (status != 1) {
//            dynamicForms.forEach(dynamicForm -> {
//                // 信息同步和信息修改不校验表单内容
//                if (!dynamicForm.getProgramName().equals(INFORMATION_SYNC) && !dynamicForm.getProgramName().equals(INFORMATION_UPDATE)) {
//                    if (EmptyUtil.isNullOrEmpty(dynamicForm.getForm())) {
//                        String message = messageSource.getMessage("application.function.form.empty",
//                                null, "应用功能表单为空", LocaleContextHolder.getLocale());
//                        throw new BusinessException(message);
//                    }
//                    if (EmptyUtil.isNullOrEmpty(dynamicForm.getExtendedColumn())) {
//                        String message = messageSource.getMessage("application.function.extended.column.empty",
//                                null, "应用功能扩展列为空", LocaleContextHolder.getLocale());
//                        throw new BusinessException(message);
//                    }
//                }
//            });
//        }
        applicationManagement.setApplicationStatus(status);
        this.updateById(applicationManagement);

        updateMenu(status, request, applicationManagement);

    }

    /**
     * 修改菜单状态
     *
     * @param status                状态
     * @param request
     * @param applicationManagement
     */
    private void updateMenu(Integer status, HttpServletRequest request, ApplicationManagement applicationManagement) {
        // 修改sso菜单状态
        String token = getToken(request);
        MenuBody menuBody = new MenuBody();
        menuBody.setStatus(status.toString());
        menuBody.setMenuName(applicationManagement.getApplicationName());
        menuBody.setMenuType("C");
        menuBody.setOrderNum(applicationManagement.getOrderNum());
        menuBody.setAppId(4L);
        menuBody.setLogoPath(applicationManagement.getLogoPath());
        menuBody.setOriginId(applicationManagement.getId());

        // 菜单统一由 OneCloud 配置：不再同步本机菜单
    }

    /**
     * 获取应用类型
     *
     * @param applicationDTO
     * @return 脚本列表
     */
    @Override
    public List<ApplicationTypeVO> getAppType(ApplicationDTO applicationDTO) {
        // 兼容旧调用：仅传 appId 时等同于 id（历史前端使用的是 appId）
        Long applicationId = Objects.nonNull(applicationDTO.getId()) ? applicationDTO.getId() : applicationDTO.getAppId();
        List<DynamicForm> dynamicForms = dynamicFormService
                .list(new LambdaQueryWrapper<DynamicForm>()
                        .eq(Objects.nonNull(applicationId), DynamicForm::getApplicationManagementId, applicationId)
                        .eq(Objects.nonNull(applicationDTO.getProgramCategory()), DynamicForm::getProgramCategory, applicationDTO.getProgramCategory()).orderByAsc(DynamicForm::getCreateTime));
        // 过滤不展示的应用类型
        if (EmptyUtil.isNotNullOrEmpty(applicationDTO.getSystemConfig())) {
            dynamicForms = dynamicForms.stream()
                    .filter(dynamicForm -> !dynamicForm.getSystemConfig().equals(applicationDTO.getSystemConfig()))
                    .toList();
        }
        // 按业务类型筛选（多选取并集）；不传则不过滤。历史数据 biz_types 为空，按「日常任务」处理。
        // 非法类型值不做校验，参与匹配后自然查不到数据
        List<String> filterBizTypes = ProjectBusinessEnum.filterValues(applicationDTO.getBizTypes());
        if (!filterBizTypes.isEmpty()) {
            dynamicForms = dynamicForms.stream()
                    .filter(dynamicForm -> ProjectBusinessEnum.orDefault(dynamicForm.getBizTypes()).stream().anyMatch(filterBizTypes::contains))
                    .toList();
        }
        List<ApplicationTypeVO> applicationTypeList = new ArrayList<>();
        for (DynamicForm dynamicForm : dynamicForms) {
            if (Objects.isNull(applicationId)) {
                // 若未传id 则需要过滤任务类型
                if (applicationTypeList.stream().anyMatch(vo -> vo.getApplicationType().equals(dynamicForm.getProgramName()))) {
                    continue;
                }
            }
            ApplicationTypeVO applicationType = new ApplicationTypeVO();
            // 设置应用类型id
            applicationType.setId(dynamicForm.getId().toString());
            // 设置应用类型名称
            applicationType.setApplicationType(dynamicForm.getProgramName());
            applicationType.setSystemConfig(dynamicForm.getSystemConfig());
            applicationType.setProgramCategory(dynamicForm.getProgramCategory());
            applicationType.setLogoPath(dynamicForm.getLogoPath());
            applicationType.setBizTypes(ProjectBusinessEnum.orDefault(dynamicForm.getBizTypes()));
            applicationTypeList.add(applicationType);
        }

        return applicationTypeList;
    }

    @Override
    public Map<Long, List<ApplicationTypeVO>> listAppType(ApplicationDTO applicationDTO) {
        List<ApplicationTypeVO> applicationTypeVOS = dynamicFormService.queryDynamicFormApplicationType(applicationDTO);
        // 先按 applicationManagementId 分组，再在每个分组内按 applicationType 去重，保持插入顺序
        return applicationTypeVOS.stream()
                .filter(vo -> Objects.nonNull(vo.getApplicationManagementId()))
                .collect(Collectors.groupingBy(
                        ApplicationTypeVO::getApplicationManagementId,
                        LinkedHashMap::new,
                        Collectors.collectingAndThen(
                                Collectors.toMap(
                                        ApplicationTypeVO::getApplicationType,
                                        p -> p,
                                        (old, newP) -> old,
                                        LinkedHashMap::new
                                ),
                                m -> new ArrayList<>(m.values())
                        )
                ));
    }

    /**
     * 根据id获取应用信息
     *
     * @param id
     * @return
     */
    @Override
    public ApplicationManagementVO getAppById(String id) {
        // 查询应用信息
        ApplicationManagement applicationManagement = this.getById(id);
        if (EmptyUtil.isNullOrEmpty(applicationManagement)) {
            String message = messageSource.getMessage("application.not.exists",
                    null, "应用不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 查询应用类型
        List<DynamicForm> dynamicForms = dynamicFormService.list(new LambdaQueryWrapper<DynamicForm>().eq(DynamicForm::getApplicationManagementId, id));
        if (EmptyUtil.isNullOrEmpty(dynamicForms)) {
            String message = messageSource.getMessage("application.type.not.exists",
                    null, "应用类型不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        List<ApplicationProgram> programTypeList = new ArrayList<>();
        for (DynamicForm dynamicForm : dynamicForms) {
            ApplicationProgram applicationProgram = new ApplicationProgram();
            // 设置应用功能名称
            applicationProgram.setProgramName(dynamicForm.getProgramName());
            // 设置脚本id
            applicationProgram.setScriptId(dynamicForm.getScriptId());
            // 设置应用logo
            applicationProgram.setLogoPath(dynamicForm.getLogoPath());
            // 设置id
            applicationProgram.setId(dynamicForm.getId());
            // 设置form
            applicationProgram.setSystemConfig(dynamicForm.getSystemConfig());
            applicationProgram.setForm(dynamicForm.getForm());
            // 设置扩展字段
            applicationProgram.setExtendedColumn(dynamicForm.getExtendedColumn());
            // 设置业务类型（历史数据按「直播间运营」兜底）
            applicationProgram.setBizTypes(ProjectBusinessEnum.orDefault(dynamicForm.getBizTypes()));
            // 设置执行优先级（历史数据按默认中级兜底）
            applicationProgram.setPriority(ScriptPriorityEnum.normalizeOrDefault(dynamicForm.getPriority()));
            programTypeList.add(applicationProgram);
        }
        // 设置应用类型
        applicationManagement.setProgramType(programTypeList);
        ApplicationManagementVO applicationManagementVO = BeanUtil.toBean(applicationManagement, ApplicationManagementVO.class);
        // 统一返回枚举编码，兼容未迁移的旧中文数据
        applicationManagementVO.setAppArea(AppAreaEnum.normalize(applicationManagement.getAppArea()));
        return applicationManagementVO;
    }

    /**
     * 获取用户菜单应用
     *
     * @return 菜单应用
     */
    @Override
    public Page<appInfoVO> getUserMenuApp(Long current, Long size) {

        List<SysMenu> sysMenus = sysMenuService.displayMenu(4L, SecurityUtils.getLoginUser().getUserId());
        if (CollUtil.isEmpty(sysMenus)) {
            return new Page<>();
        }

        List<ApplicationManagement> list = this.list();
        if (EmptyUtil.isNullOrEmpty(list)) {
            return new Page<>();
        }

        // 递归收集所有菜单节点中有权限的应用ID（originId）
        Set<Long> permittedAppIds = new HashSet<>();
        collectPermittedAppIds(sysMenus, permittedAppIds);

        // 过滤出本地应用表中存在且有权限的应用
        List<appInfoVO> appList = list.stream()
                .filter(app -> permittedAppIds.contains(app.getId()))
                .map(app -> {
                    appInfoVO vo = new appInfoVO();
                    vo.setId(String.valueOf(app.getId()));
                    vo.setApplicationName(app.getApplicationName());
                    vo.setLogoPath(app.getLogoPath());
                    return vo;
                })
                .collect(Collectors.toList());

        // 内存分页
        long total = appList.size();
        int start = (int) ((current - 1) * size);
        int end = (int) Math.min(start + size, total);

        List<appInfoVO> pageRecords = new ArrayList<>();
        if (start < total) {
            pageRecords = appList.subList(start, end);
        }

        Page<appInfoVO> resultPage = new Page<>();
        resultPage.setRecords(pageRecords);
        resultPage.setTotal(total);
        resultPage.setSize(size);
        resultPage.setCurrent(current);
        return resultPage;
    }

    /**
     * 递归收集所有菜单节点的originId
     */
    private void collectPermittedAppIds(List<SysMenu> menus, Set<Long> permittedAppIds) {
        if (EmptyUtil.isNullOrEmpty(menus)) {
            return;
        }
        for (SysMenu menu : menus) {
            // 只收集状态为0（正常）的菜单节点
            if ("0".equals(menu.getStatus()) && menu.getOriginId() != null && !menu.getOriginId().isEmpty()) {
                try {
                    permittedAppIds.add(Long.parseLong(menu.getOriginId()));
                } catch (NumberFormatException e) {
                    // 忽略无法解析的originId
                }
            }
            // 递归处理子菜单
            if (menu.getChildren() != null && !menu.getChildren().isEmpty()) {
                collectPermittedAppIds(menu.getChildren(), permittedAppIds);
            }
        }
    }

    @Override
    public String buildAndInitDefaultApp(String deviceName) throws IOException {
        String packageName = "com.callfans";
        // 1.若应用列表中无callfans内置软件
        ExecResult execResult = ExecLocal.execCommand(new CheckApkCmd(deviceName, packageName));
        log.info("应用安装情况{}", JSONUtil.parse(execResult));
        if (execResult.getStates() && execResult.getResult().isEmpty()) {
            // 安装软件
            ExecLocal.execCommand(new InstallApkCmd(deviceName, callfansApkPath));
        }
//        String deviceTcpPort = ApkTcpCmd.getPortByIp(deviceName);
        if (!NetUtil.isOpen(NetUtil.createAddress(deviceName, 8080), 1000)) {
            log.info("{}:8080 端口 -> 127.0.0.1:{}, 开启", deviceName, 8080);
            // 开启tcp 8080 端口
//            ExecLocal.execCommand(new ApkTcpCmd(deviceName));
        }
        ExecLocal.execCommand(new OpenAccessible(deviceName));
        ExecResult process = ExecLocal.execCommand(new CheckProcessCmd(deviceName, packageName));
        log.info("应用进程情况{}", JSONUtil.parse(process));
        if (process.getStates() && StrUtil.isBlank(process.getResult())) {
            // 开启应用
            ExecResult openResult = ExecLocal.execCommand(new AppOpenCmd(deviceName, packageName, "com.callfans.MainActivity"));
            if (openResult.getStates()) {
                // 返回上一页
                ExecLocal.execCommand(new GoBackCmd(deviceName));
            }
        }
        return "8080";
    }
}
