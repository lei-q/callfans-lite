package cn.callfans.social.api.config.server.listener;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.server.listener.excel.model.AccountExcelModel;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.ExcelWriter;
import com.alibaba.excel.write.metadata.WriteSheet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 账号导入表头校验：必填列缺失必须拦截，模板末尾追加的「二次验证」可选列允许缺失。
 */
class AccountExcelHeaderTest {

    /** 新模板（11 列，含可选的二次验证） */
    private static final List<String> HEAD_NEW = Arrays.asList(
            "昵称", "*用户名", "*密码", "*邮箱", "*邮箱密码", "验证连接", "验证密钥", "设备IP", "备注", "地区", "二次验证");

    /** 老模板（10 列，无二次验证列） */
    private static final List<String> HEAD_LEGACY = Arrays.asList(
            "昵称", "*用户名", "*密码", "*邮箱", "*邮箱密码", "验证连接", "验证密钥", "设备IP", "备注", "地区");

    @Test
    @DisplayName("新模板 11 列表头通过校验")
    void acceptsNewTemplateHead() {
        assertTrue(AccountExcelListener.isHead(HEAD_NEW, AccountExcelModel.class));
    }

    @Test
    @DisplayName("老模板缺二次验证列仍通过校验（可选列）")
    void acceptsLegacyHeadWithoutOptionalColumn() {
        assertTrue(AccountExcelListener.isHead(HEAD_LEGACY, AccountExcelModel.class));
    }

    @Test
    @DisplayName("英文模板表头（本地化翻译值）同样通过校验")
    void acceptsLocalizedHead() {
        // UploadRecordsController#getLocalizedAccountHead 只为部分字段配了 i18n key，
        // 验证连接/验证密钥/昵称/备注/地区 在英文模板里仍是注解中文值
        List<String> head = Arrays.asList(
                "昵称", "Account", "Account Password", "Email", "Email Password",
                "验证连接", "验证密钥", "Device IP", "备注", "地区", "Two-Factor Authentication");

        assertTrue(AccountExcelListener.isHead(head, AccountExcelModel.class, AccountExcelHeaderTest::enUs));
    }

    /** en_US 的 excel.header.account.* 取值（与 messages_en_US.properties 一致） */
    private static String enUs(String key) {
        return switch (key) {
            case "excel.header.account.username" -> "Account";
            case "excel.header.account.password" -> "Account Password";
            case "excel.header.account.email" -> "Email";
            case "excel.header.account.email.password" -> "Email Password";
            case "excel.header.account.two.factor.auth" -> "Two-Factor Authentication";
            case "excel.header.account.device.ip" -> "Device IP";
            default -> null;
        };
    }

    @Test
    @DisplayName("表头错误被 EasyExcel 包裹后仍能被识别（不退化宽松读取）")
    void detectsWrappedHeaderMismatch() {
        RuntimeException wrapped = new RuntimeException("Convert exception!",
                new IllegalStateException(AccountExcelListener.HEAD_MISMATCH_MESSAGE));

        assertTrue(AccountExcelListener.isHeaderMismatch(wrapped));
        assertTrue(AccountExcelListener.isHeaderMismatch(
                new IllegalStateException(AccountExcelListener.HEAD_MISMATCH_MESSAGE)));
        assertFalse(AccountExcelListener.isHeaderMismatch(new RuntimeException("文件读取失败")));
        assertFalse(AccountExcelListener.isHeaderMismatch(null));
    }

    @Test
    @DisplayName("缺必填列「验证连接」被拦截")
    void rejectsHeadMissingRequiredColumn() {
        List<String> head = new ArrayList<>(HEAD_NEW);
        head.remove("验证连接");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> AccountExcelListener.isHead(head, AccountExcelModel.class));
        assertEquals("表头不一致，文件格式不一致", ex.getMessage());
    }

    @Test
    @DisplayName("二次验证落在第 11 列（index 10），不会挤占验证密钥")
    void mapsOptionalColumnAtLastIndex() {
        // 11 列：末列为二次验证
        String newTemplate = readBack(writeSheet(HEAD_NEW, Arrays.asList(
                "nick", "acc", "pwd", "mail", "mailPwd", "http://pickup/x", "pass:key", "1.1.1.1", "remark", "china", "JBSWY3DP")));
        // 10 列：老模板没有二次验证
        String legacyTemplate = readBack(writeSheet(HEAD_LEGACY, Arrays.asList(
                "nick", "acc", "pwd", "mail", "mailPwd", "http://pickup/x", "pass:key", "1.1.1.1", "remark", "china")));

        assertEquals("JBSWY3DP", newTemplate);
        assertEquals("pass:key", readBackVerifiedKey(HEAD_NEW));
        assertNull(legacyTemplate);
    }

    private static byte[] writeSheet(List<String> head, List<String> row) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<List<String>> headList = new ArrayList<>();
        head.forEach(h -> headList.add(List.of(h)));
        ExcelWriter writer = EasyExcel.write(out).head(headList).build();
        WriteSheet sheet = EasyExcel.writerSheet("账号数据").build();
        writer.write(List.of(row), sheet);
        writer.finish();
        return out.toByteArray();
    }

    private static List<AccountExcelModel> readRows(byte[] xlsx) {
        List<AccountExcelModel> rows = EasyExcel.read(new ByteArrayInputStream(xlsx))
                .head(AccountExcelModel.class)
                .sheet()
                .doReadSync();
        assertEquals(1, rows.size());
        return rows;
    }

    private static String readBack(byte[] xlsx) {
        return readRows(xlsx).get(0).getTwiceCheck();
    }

    private static String readBackVerifiedKey(List<String> head) {
        byte[] xlsx = writeSheet(head, Arrays.asList(
                "nick", "acc", "pwd", "mail", "mailPwd", "http://pickup/x", "pass:key", "1.1.1.1", "remark", "china", "JBSWY3DP"));
        return readRows(xlsx).get(0).getVerifiedKey();
    }
}
