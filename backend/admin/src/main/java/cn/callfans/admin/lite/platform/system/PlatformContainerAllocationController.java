package cn.callfans.admin.lite.platform.system;

import cn.callfans.admin.mobile.controller.device.MobileDeviceController;
import cn.callfans.admin.mobile.controller.device.req.AddDeviceOrgReq;
import cn.callfans.admin.mobile.controller.device.req.SelectMobileDeviceUserReq;
import cn.callfans.admin.mobile.controller.device.req.SelectUserMobileDeviceReq;
import cn.callfans.admin.social.controller.device.MobileController;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.mobile.api.service.device.dto.PageUserMobileDeviceDTO;
import cn.callfans.social.api.config.api.dto.device.MobilePageDTO;
import cn.callfans.social.api.config.api.vo.suite.DeviceSuiteVo;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Platform「容器资源管理」（容器 ↔ 系统用户）：路径与 platform 的 {@code /allocation/container/**} 一致。
 * platform 里这几个接口分别转调 social 设备分页、mobile 的 /device/org/update、/device/select/*；
 * Lite 里设备与「设备-用户」关系表（mobile_device_org）都在本机，直接调用本机的同一批服务，并转成 platform 的返回字段。
 */
@RestController
@RequestMapping("/platform/allocation/container")
public class PlatformContainerAllocationController {
    private final MobileController socialDevices;
    private final MobileDeviceController mobileDevices;

    public PlatformContainerAllocationController(MobileController socialDevices, MobileDeviceController mobileDevices) {
        this.socialDevices = socialDevices;
        this.mobileDevices = mobileDevices;
    }

    /** 查询参数：current、size、condition（所有者/所属服务器/设备IP/设备版本/设备分组/备注）。 */
    public static class ContainerPageDTO {
        private Long current;
        private Long size;
        private String condition;

        public Long getCurrent() { return current; }
        public void setCurrent(Long current) { this.current = current; }
        public Long getSize() { return size; }
        public void setSize(Long size) { this.size = size; }
        public String getCondition() { return condition; }
        public void setCondition(String condition) { this.condition = condition; }
    }

    @PostMapping("/page")
    public AjaxResult<?> page(@RequestBody ContainerPageDTO dto) {
        MobilePageDTO q = new MobilePageDTO();
        q.setCurrent(dto.getCurrent() == null || dto.getCurrent() < 1 ? 1 : dto.getCurrent());
        q.setSize(dto.getSize() == null || dto.getSize() < 1 ? 20 : dto.getSize());
        q.setCondition(dto.getCondition());
        AjaxResult<?> r = socialDevices.page(q);
        if (r.getCode() != 200 || !(r.getData() instanceof IPage<?> src)) return r;
        Page<Map<String, Object>> out = new Page<>(src.getCurrent(), src.getSize(), src.getTotal());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object o : src.getRecords()) {
            if (!(o instanceof DeviceSuiteVo d)) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("deviceId", d.getDeviceId());
            m.put("deviceIp", d.getDeviceIp());
            m.put("server", d.getServer());
            m.put("deviceVersion", d.getArmArea());
            m.put("suiteNames", d.getSuiteName());
            m.put("remark", d.getRemark());
            m.put("isLock", d.getIsLock());
            m.put("owner", d.getOwner());
            m.put("creator", d.getCreator());
            m.put("userInfos", d.getUserInfos());
            rows.add(m);
        }
        out.setRecords(rows);
        return AjaxResult.success(out);
    }

    /** 分配容器：bindDirection=true 为「容器分配系统用户」，false 为「系统用户分配容器」。 */
    @PostMapping("/allocate")
    public AjaxResult<?> allocate(@RequestBody AddDeviceOrgReq dto) {
        return mobileDevices.update(dto);
    }

    /** 按用户查容器（用户已拥有的容器）。 */
    @PostMapping("/user/list")
    public AjaxResult<?> userContainers(@RequestBody SelectUserMobileDeviceReq dto) {
        AjaxResult<?> r = mobileDevices.selectDevice(dto);
        if (r.getCode() != 200 || !(r.getData() instanceof IPage<?> src)) return r;
        Page<Map<String, Object>> out = new Page<>(src.getCurrent(), src.getSize(), src.getTotal());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object o : src.getRecords()) {
            if (!(o instanceof PageUserMobileDeviceDTO d)) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("deviceId", d.getDeviceId());
            m.put("deviceIp", d.getDeviceIp());
            m.put("server", d.getServer());
            m.put("deviceVersion", d.getDeviceVersion());
            m.put("suiteNames", d.getSuiteName());
            m.put("remark", d.getRemark());
            m.put("isLock", d.getIsLock());
            m.put("userInfos", d.getUserInfos());
            rows.add(m);
        }
        out.setRecords(rows);
        return AjaxResult.success(out);
    }

    /** 按容器查用户（容器已分配给哪些用户）。 */
    @PostMapping("/list")
    public AjaxResult<?> containerUsers(@RequestBody SelectMobileDeviceUserReq dto) {
        return mobileDevices.selectUser(dto);
    }
}
