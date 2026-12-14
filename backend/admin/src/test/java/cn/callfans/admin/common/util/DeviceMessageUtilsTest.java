package cn.callfans.admin.common.util;

import cn.callfans.commons.utils.DeviceMessageUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * {@link DeviceMessageUtils} 设备形态术语统一处理测试。
 */
class DeviceMessageUtilsTest {

    @Test
    @DisplayName("null 和空白原样返回")
    void blankShouldStayBlank() {
        assertNull(DeviceMessageUtils.sanitize(null));
        assertEquals("", DeviceMessageUtils.sanitize(""));
        assertEquals("   ", DeviceMessageUtils.sanitize("   "));
    }

    @Test
    @DisplayName("百度盒子统一成设备")
    void baiduBoxShouldBecomeDevice() {
        assertEquals("设备解析失败：connection timeout",
                DeviceMessageUtils.sanitize("百度盒子解析失败：connection timeout"));
    }

    @Test
    @DisplayName("云机、云手机统一成设备")
    void cloudPhoneShouldBecomeDevice() {
        assertEquals("设备未运行", DeviceMessageUtils.sanitize("云机未运行"));
        assertEquals("设备编号不可为空", DeviceMessageUtils.sanitize("云手机编号不可为空"));
    }

    @Test
    @DisplayName("盒子、板卡、芯片统一成设备")
    void hardwareTermsShouldBecomeDevice() {
        assertEquals("设备重启失败", DeviceMessageUtils.sanitize("盒子重启失败"));
        assertEquals("重启设备节点失败", DeviceMessageUtils.sanitize("重启板卡节点失败"));
        assertEquals("暂不支持的设备类型", DeviceMessageUtils.sanitize("暂不支持的芯片类型"));
    }

    @Test
    @DisplayName("vmSN 是需要保留的技术标识,不做替换")
    void vmSnShouldStayUnchanged() {
        assertEquals("当前设备已满载，没有可用的 vmSN",
                DeviceMessageUtils.sanitize("当前芯片已满载，没有可用的 vmSN"));
    }

    @Test
    @DisplayName("vmaos 平台域名和名称不对外暴露")
    void vmaosShouldNotLeak() {
        assertEquals("调用 设备服务 失败",
                DeviceMessageUtils.sanitize("调用 https://openapi.vmaos.com/open-api/phone/start 失败"));
        assertEquals("调用 设备服务 失败",
                DeviceMessageUtils.sanitize("调用 openapi.vmaos.com 失败"));
        assertEquals("设备 接口调用失败", DeviceMessageUtils.sanitize("vmaos 接口调用失败"));
    }

    @Test
    @DisplayName("固定短语优先替换,避免出现设备设备")
    void phraseShouldBeReplacedBeforeSingleTerm() {
        assertEquals("未在设备列表中查询到该设备",
                DeviceMessageUtils.sanitize("未在盒子实时设备列表中查询到该设备"));
    }

    @Test
    @DisplayName("英文 AIBOX / cloud phone 统一成 device")
    void englishTermsShouldBecomeDevice() {
        assertEquals("Failed to resolve device: connection timeout",
                DeviceMessageUtils.sanitize("Failed to resolve AIBOX device: connection timeout"));
        assertEquals("Failed to resolve device: timeout",
                DeviceMessageUtils.sanitize("Failed to resolve AIBOX: timeout"));
        assertEquals("The device is offline", DeviceMessageUtils.sanitize("The cloud phone is offline"));
    }

    @Test
    @DisplayName("繁体文案输出繁体設備")
    void traditionalMessageShouldUseTraditionalDeviceWord() {
        assertEquals("設備解析失敗：timeout",
                DeviceMessageUtils.sanitize("百度盒子解析失敗：timeout"));
    }

    @Test
    @DisplayName("已经是设备的文案保持不变")
    void alreadyDeviceMessageShouldStayUnchanged() {
        assertEquals("设备正在处理其他指令", DeviceMessageUtils.sanitize("设备正在处理其他指令"));
    }
}