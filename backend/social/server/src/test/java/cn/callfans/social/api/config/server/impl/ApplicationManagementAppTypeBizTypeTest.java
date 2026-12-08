package cn.callfans.social.api.config.server.impl;

import cn.callfans.social.api.config.api.dto.appllication.ApplicationDTO;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.enums.ProjectBusinessEnum;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.callfans.social.api.config.api.vo.app.ApplicationTypeVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * /application/management/type 业务场景筛选与返回字段测试：
 * 无参数、单类型、多类型、历史数据(NULL)与新增数据一致性、非法值。
 */
class ApplicationManagementAppTypeBizTypeTest {

    /** 口碑维护（后端枚举编码） */
    private static final String REP = ProjectBusinessEnum.WORD_OF_MOUTH_MAINTENANCE.name();
    /** 直播间运营（后端枚举编码） */
    private static final String LIVE = ProjectBusinessEnum.LIVE_ROOM_OPERATION.name();
    /** 日常任务（后端枚举编码，默认值） */
    private static final String DAILY = ProjectBusinessEnum.DAILY_TASK.name();

    private ApplicationManagementServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        primeLambdaCache(DynamicForm.class);
        service = new ApplicationManagementServiceImpl();
        IDynamicFormService dynamicFormService = mock(IDynamicFormService.class);
        // 数据集：1=历史(NULL) 2=历史(空数组) 3=口碑 4=直播 5=口碑+直播 6=日常
        List<DynamicForm> data = List.of(
                form(1L, "历史NULL", null),
                form(2L, "历史空", List.of()),
                form(3L, "口碑", List.of(REP)),
                form(4L, "直播", List.of(LIVE)),
                form(5L, "双类型", List.of(REP, LIVE)),
                form(6L, "日常", List.of(DAILY)));
        when(dynamicFormService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(data);
        Field f = ApplicationManagementServiceImpl.class.getDeclaredField("dynamicFormService");
        f.setAccessible(true);
        f.set(service, dynamicFormService);
    }

    private static DynamicForm form(Long id, String name, List<String> bizTypes) {
        DynamicForm f = new DynamicForm();
        f.setId(id);
        f.setProgramName(name);
        f.setSystemConfig(0);
        f.setBizTypes(bizTypes);
        return f;
    }

    private List<String> ids(ApplicationDTO dto) {
        return service.getAppType(dto).stream().map(ApplicationTypeVO::getId).collect(Collectors.toList());
    }

    private ApplicationDTO dto(String... types) {
        ApplicationDTO dto = new ApplicationDTO();
        dto.setId(1L);
        if (types != null && types.length > 0) {
            dto.setBizTypes(new ArrayList<>(Arrays.asList(types)));
        }
        return dto;
    }

    @Test
    @DisplayName("无参数：返回全部，历史数据 bizTypes 兜底为日常任务")
    void noFilter() {
        List<ApplicationTypeVO> result = service.getAppType(dto());
        assertEquals(List.of("1", "2", "3", "4", "5", "6"), result.stream().map(ApplicationTypeVO::getId).toList());
        Map<String, List<String>> types = result.stream()
                .collect(Collectors.toMap(ApplicationTypeVO::getId, ApplicationTypeVO::getBizTypes));
        assertEquals(List.of(DAILY), types.get("1"));
        assertEquals(List.of(DAILY), types.get("2"));
        assertEquals(List.of(REP), types.get("3"));
        assertEquals(List.of(REP, LIVE), types.get("5"));
        assertEquals(List.of(DAILY), types.get("6"));
    }

    @Test
    @DisplayName("空数组参数等同不传")
    void emptyFilter() {
        ApplicationDTO dto = dto();
        dto.setBizTypes(Collections.emptyList());
        assertEquals(List.of("1", "2", "3", "4", "5", "6"), ids(dto));
    }

    @Test
    @DisplayName("单类型：日常任务 = 历史数据 + 日常")
    void singleDaily() {
        assertEquals(List.of("1", "2", "6"), ids(dto(DAILY)));
    }

    @Test
    @DisplayName("单类型：直播间运营 = 直播 + 双类型")
    void singleLive() {
        assertEquals(List.of("4", "5"), ids(dto(LIVE)));
    }

    @Test
    @DisplayName("单类型：口碑维护 = 口碑 + 双类型，不含历史数据")
    void singleReputation() {
        assertEquals(List.of("3", "5"), ids(dto(REP)));
    }

    @Test
    @DisplayName("多类型组合：取并集")
    void multi() {
        assertEquals(List.of("3", "4", "5"), ids(dto(REP, LIVE)));
        // 重复值去重
        assertEquals(List.of("3", "5"), ids(dto(REP, REP)));
    }

    @Test
    @DisplayName("非法类型值：不报错，匹配不到数据返回空")
    void invalid() {
        assertEquals(List.of(), ids(dto("未知类型")));
        // 合法 + 非法混合：合法值仍可命中
        assertEquals(List.of("3", "5"), ids(dto(REP, "未知类型")));
    }

    @Test
    @DisplayName("枚举：orDefault / normalize / filterValues")
    void enumHelpers() {
        assertEquals(ProjectBusinessEnum.DAILY_TASK, ProjectBusinessEnum.DEFAULT);
        assertEquals(List.of(DAILY), ProjectBusinessEnum.orDefault(null));
        assertEquals(List.of(DAILY), ProjectBusinessEnum.orDefault(List.of("脏数据")));
        assertEquals(List.of(REP), ProjectBusinessEnum.orDefault(List.of(REP)));
        assertEquals(List.of(), ProjectBusinessEnum.normalize(null));
        assertEquals(List.of(LIVE, REP), ProjectBusinessEnum.normalize(Arrays.asList(LIVE, " ", null, REP, LIVE)));
        // 落库规范化丢弃非法值
        assertEquals(List.of(REP), ProjectBusinessEnum.normalize(Arrays.asList(REP, "未知类型")));
        // 筛选值保留非法值，用于"查不到即空"
        assertEquals(List.of(REP, "未知类型"), ProjectBusinessEnum.filterValues(Arrays.asList(REP, " 未知类型 ", null, " ", REP)));
    }

    @SuppressWarnings("unchecked")
    private static void primeLambdaCache(Class<?> entity) {
        try {
            Field cacheField = Class.forName("com.baomidou.mybatisplus.core.toolkit.LambdaUtils")
                    .getDeclaredField("COLUMN_CACHE_MAP");
            cacheField.setAccessible(true);
            Map<String, Map<String, com.baomidou.mybatisplus.core.toolkit.support.ColumnCache>> cache =
                    (Map<String, Map<String, com.baomidou.mybatisplus.core.toolkit.support.ColumnCache>>) cacheField.get(null);
            Map<String, com.baomidou.mybatisplus.core.toolkit.support.ColumnCache> inner = new java.util.HashMap<>();
            for (Field f : entity.getDeclaredFields()) {
                String name = f.getName();
                String key = com.baomidou.mybatisplus.core.toolkit.LambdaUtils.formatKey(name);
                inner.put(key, new com.baomidou.mybatisplus.core.toolkit.support.ColumnCache(name, name + " AS " + name));
            }
            cache.put(entity.getName(), inner);
        } catch (Exception ex) {
            throw new RuntimeException("反射注入 MyBatis-Plus lambda 缓存失败", ex);
        }
    }
}
