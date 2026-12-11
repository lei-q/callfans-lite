package cn.callfans.social.api.config.api.entities;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 应用功能 id 必须按字符串返回：19 位雪花 id 超过 JS 安全整数范围，按数字返回会被前端四舍五入 */
class ApplicationProgramJsonTest {
    @Test
    void idIsSerializedAsString() throws Exception {
        ApplicationProgram p = new ApplicationProgram();
        p.setId(2026850704039272450L);
        p.setProgramName("发布Reel帖");
        String json = new ObjectMapper().writeValueAsString(p);
        assertTrue(json.contains("\"id\":\"2026850704039272450\""), json);
    }
}