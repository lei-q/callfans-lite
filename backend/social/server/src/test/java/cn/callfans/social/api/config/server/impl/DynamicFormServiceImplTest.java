package cn.callfans.social.api.config.server.impl;

import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.enums.ProjectBusinessEnum;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-011：按「登录」业务场景挑选应用功能脚本。
 */
class DynamicFormServiceImplTest {

    private static DynamicForm form(long id, String scriptId, LocalDateTime updateTime, List<String> bizTypes) {
        DynamicForm form = new DynamicForm();
        form.setId(id);
        form.setProgramName("登录");
        form.setScriptId(scriptId);
        form.setUpdateTime(updateTime);
        form.setBizTypes(bizTypes);
        return form;
    }

    @Test
    @DisplayName("ProjectBusinessEnum 新增 LOGIN：可解析、i18n key 正确")
    void loginEnumValue() {
        assertEquals("LOGIN", ProjectBusinessEnum.LOGIN.name());
        assertEquals("LOGIN", ProjectBusinessEnum.LOGIN.getValue());
        assertEquals("dispatch.project.business.login", ProjectBusinessEnum.LOGIN.getContent());
        assertEquals("project.business", ProjectBusinessEnum.LOGIN.getGroupContent());
        assertEquals(ProjectBusinessEnum.LOGIN, ProjectBusinessEnum.ofCode("LOGIN"));
        assertNull(ProjectBusinessEnum.ofCode("login"));
    }

    @Test
    @DisplayName("历史 biz_types 为 NULL/空 → orDefault 仍是 DAILY_TASK，不算登录")
    void orDefaultNullStillDailyTask() {
        assertEquals(List.of("DAILY_TASK"), ProjectBusinessEnum.orDefault(null));
        assertEquals(List.of("DAILY_TASK"), ProjectBusinessEnum.orDefault(List.of()));
        assertFalse(ProjectBusinessEnum.orDefault(null).contains("LOGIN"));
    }

    @Test
    @DisplayName("多个「登录」场景功能 → 取 update_time 最接近当前时间（最新）的那条脚本")
    void pickLatestUpdatedLoginForm() {
        LocalDateTime now = LocalDateTime.now();
        DynamicForm older = form(1L, "older-script", now.minusDays(5), List.of("LOGIN"));
        DynamicForm newer = form(2L, "newer-script", now.minusHours(1), List.of("DAILY_TASK", "LOGIN"));
        DynamicForm unrelated = form(3L, "other-script", now, List.of("DAILY_TASK"));

        DynamicForm picked = DynamicFormServiceImpl.pickLatestLoginForm(Arrays.asList(older, newer, unrelated));
        assertEquals("newer-script", picked.getScriptId());
    }

    @Test
    @DisplayName("update_time 相同 → 取 id 最大那条")
    void tieBreakByIdDesc() {
        LocalDateTime same = LocalDateTime.now().minusMinutes(10);
        DynamicForm lower = form(10L, "s-low", same, List.of("LOGIN"));
        DynamicForm higher = form(20L, "s-high", same, List.of("LOGIN"));

        DynamicForm picked = DynamicFormServiceImpl.pickLatestLoginForm(Arrays.asList(lower, higher));
        assertEquals("s-high", picked.getScriptId());
    }

    @Test
    @DisplayName("最新一条 script_id 为空/空白 → 跳过，取次新有效脚本")
    void skipBlankScriptId() {
        LocalDateTime now = LocalDateTime.now();
        DynamicForm blank = form(3L, "   ", now, List.of("LOGIN"));
        DynamicForm valid = form(2L, "valid-script", now.minusMinutes(1), List.of("LOGIN"));

        DynamicForm picked = DynamicFormServiceImpl.pickLatestLoginForm(Arrays.asList(valid, blank));
        assertEquals("valid-script", picked.getScriptId());
    }

    @Test
    @DisplayName("无 LOGIN 场景功能（或 update_time 为空）→ 返回 null")
    void noLoginFormReturnsNull() {
        assertNull(DynamicFormServiceImpl.pickLatestLoginForm(null));
        assertNull(DynamicFormServiceImpl.pickLatestLoginForm(List.of()));
        assertNull(DynamicFormServiceImpl.pickLatestLoginForm(List.of(
                form(1L, "s1", LocalDateTime.now(), List.of("DAILY_TASK")))));
        // 无 LOGIN 场景，即使 script 非空也不命中
        DynamicForm noBiz = form(2L, "s2", LocalDateTime.now(), null);
        assertNull(DynamicFormServiceImpl.pickLatestLoginForm(List.of(noBiz)));
    }

    @Test
    @DisplayName("有 LOGIN 场景但 update_time 为空的旧数据仍可命中（放最后，无其它候选时选中）")
    void nullUpdateTimeStillSelectable() {
        DynamicForm noTime = form(1L, "legacy-script", null, List.of("LOGIN"));
        assertEquals("legacy-script", DynamicFormServiceImpl.pickLatestLoginForm(List.of(noTime)).getScriptId());
        // 有更新的（有时间）时，空时间排最后
        DynamicForm timed = form(2L, "timed-script", LocalDateTime.now().minusDays(1), List.of("LOGIN"));
        assertEquals("timed-script", DynamicFormServiceImpl.pickLatestLoginForm(List.of(noTime, timed)).getScriptId());
        assertTrue(DynamicFormServiceImpl.pickLatestLoginForm(List.of(timed)).getScriptId().startsWith("timed"));
    }
}
