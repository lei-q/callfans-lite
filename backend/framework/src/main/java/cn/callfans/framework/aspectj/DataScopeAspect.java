package cn.callfans.framework.aspectj;

import java.util.*;

import cn.callfans.commons.aspectj.DataScopeParams;
import cn.callfans.commons.reflect.ObjectUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.stereotype.Component;
import cn.callfans.commons.annotation.DataScope;
import cn.callfans.commons.core.domain.BaseEntity;
import cn.callfans.commons.core.domain.entity.SysRole;
import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.core.text.Convert;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.commons.utils.StringUtils;
import cn.callfans.framework.security.context.PermissionContextHolder;

/**
 * 数据过滤处理
 *
 * @author leiqiang
 */
@Aspect
@Component
public class DataScopeAspect
{
    /**
     * 全部数据权限
     */
    public static final String DATA_SCOPE_ALL = "1";

    /**
     * 自定数据权限
     */
    public static final String DATA_SCOPE_CUSTOM = "2";

    /**
     * 部门数据权限
     */
    public static final String DATA_SCOPE_DEPT = "3";

    /**
     * 部门及以下数据权限
     */
    public static final String DATA_SCOPE_DEPT_AND_CHILD = "4";

    /**
     * 仅本人数据权限
     */
    public static final String DATA_SCOPE_SELF = "5";

    /**
     * 数据权限过滤关键字
     */
    public static final String DATA_SCOPE = "dataScope";
    public static final String PARAMS = "params";

    @Around("@annotation(controllerDataScope)")
    public Object doAround(ProceedingJoinPoint point, DataScope controllerDataScope) throws Throwable {
        clearDataScope(point);
        return handleDataScope(point, controllerDataScope);
    }

    protected Object handleDataScope(final ProceedingJoinPoint joinPoint, DataScope controllerDataScope) throws Throwable {
        // 获取当前的用户
        LoginUser loginUser = SecurityUtils.getLoginUser();
        Object[] args = joinPoint.getArgs();
        DataScopeParams dataScopeParams = new DataScopeParams();
        if (Objects.nonNull(loginUser)) {
            SysUser currentUser = loginUser.getUser();
            // 如果是超级管理员，则不过滤数据
            StringBuilder sqlString = new StringBuilder();
            if (Objects.nonNull(currentUser) && !currentUser.isAdmin()) {
                String permission = StrUtil.blankToDefault(controllerDataScope.permission(), PermissionContextHolder.getContext());

                sqlString = dataScopeFilter(joinPoint, currentUser, controllerDataScope.userAlias(), controllerDataScope.onlyMyself(), permission, dataScopeParams);
            }
            if (args.length > 0 && !(args[0] instanceof String)) {
                Object requestDTO = ObjectUtil.addField(args[0], PARAMS, Map.class);
                Map<String, String> dataScope = new HashMap<>();
                if (StrUtil.isNotBlank(sqlString.toString())) {
                    dataScope.put(DATA_SCOPE, StrUtil.format(" ({})", sqlString.substring(4)));
                }
                ReflectUtil.setFieldValue(requestDTO, PARAMS, dataScope);
                args[0] = requestDTO;
            }

            if (args.length > 1 && (args[args.length - 1] instanceof DataScopeParams)) {
                if (StrUtil.isNotBlank(sqlString.toString())) {
                    dataScopeParams.setExtendSql(StrUtil.format(" ({})", sqlString.substring(4)));
                }
                args[args.length - 1] = dataScopeParams;
            }
        }
        return joinPoint.proceed(args);
    }

    /**
     * 数据范围过滤
     *
     * @param joinPoint       切点
     * @param user            用户
     * @param userAlias       用户别名
     * @param permission      权限字符
     * @param dataScopeParams
     */
    public static StringBuilder dataScopeFilter(ProceedingJoinPoint joinPoint, SysUser user, String userAlias, boolean onlyMyself, String permission, DataScopeParams dataScopeParams) throws Throwable {
        StringBuilder sqlString = new StringBuilder();
        List<String> conditions = new ArrayList<String>();

        // 没有角色行时不做数据范围拼接（Lite 的可见性由 SecurityUtils.isAdmin + social_user_account 决定）
        if (user.getRoles() == null || user.getRoles().isEmpty()) {
            return sqlString;
        }
        for (SysRole role : user.getRoles()) {
            String dataScope = role.getDataScope();
            if (!DATA_SCOPE_CUSTOM.equals(dataScope) && conditions.contains(dataScope)) {
                continue;
            }
            if (StrUtil.isNotBlank(permission) && CollUtil.isNotEmpty(role.getPermissions())

                    && !CollUtil.containsAny(role.getPermissions(), StrUtil.split(permission, StrUtil.COMMA))) {
                continue;
            }
            if (DATA_SCOPE_ALL.equals(dataScope)) {
                sqlString = new StringBuilder();
                conditions.add(dataScope);
                dataScopeParams.setOnlyMyself(false);
                break;
//            } else if (DATA_SCOPE_CUSTOM.equals(dataScope)) {
//                sqlString.append(StrUtil.format(
//                        " OR {}.dept_id IN ( SELECT dept_id FROM sys_role_dept WHERE role_id = {} ) ", deptAlias,
//                        role.getRoleId()));
//            } else if (DATA_SCOPE_DEPT.equals(dataScope)) {
//                sqlString.append(StrUtil.format(" OR {}.dept_id = {} ", deptAlias, user.getDeptId()));
//            } else if (DATA_SCOPE_DEPT_AND_CHILD.equals(dataScope)) {
//                sqlString.append(StrUtil.format(
//                        " OR {}.dept_id IN ( SELECT dept_id FROM sys_dept WHERE dept_id = {} or find_in_set( {} , ancestors ) )",
//                        deptAlias, user.getDeptId(), user.getDeptId()));
            } else if (DATA_SCOPE_SELF.equals(dataScope)) {
                dataScopeParams.setOnlyMyself(true);
                if (onlyMyself) {
                    if (StrUtil.isNotBlank(userAlias)){
                        sqlString.append(StrUtil.format(" OR {}.creator_id = {} ", userAlias, user.getUserId()));
                    }else {
                        sqlString.append(StrUtil.format(" OR creator_id = {} ", user.getUserId()));
                    }
                } else {
                    // 数据权限为仅本人且没有userAlias别名不查询任何数据
//                    sqlString.append(StrUtil.format(" OR {}.dept_id = 0 ", deptAlias));
                    sqlString.append(StrUtil.format(" OR dept_id = 0 "));
                }
            }
            conditions.add(dataScope);
        }

        // 多角色情况下，所有角色都不包含传递过来的权限字符，这个时候sqlString也会为空，所以要限制一下,不查询任何数据
        if (CollUtil.isEmpty(conditions)) {
//            sqlString.append(StrUtil.format(" OR {}.dept_id = 0 ", deptAlias));
            sqlString.append(StrUtil.format(" OR dept_id = 0 "));
        }


        return sqlString;
    }

    /**
     * 拼接权限sql前先清空params.dataScope参数防止注入
     */
    private void clearDataScope(final JoinPoint joinPoint) {
        Object params = joinPoint.getArgs()[0];
        /*if (Objects.nonNull(params) && params instanceof BaseProfile) {
            BaseProfile baseEntity = (BaseProfile) params;
            baseEntity.getParams().put(DATA_SCOPE, "");
        }*/
    }
}
