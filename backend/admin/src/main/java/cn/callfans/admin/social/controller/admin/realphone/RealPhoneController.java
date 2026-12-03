package cn.callfans.admin.social.controller.admin.realphone;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.realphone.RealPhoneDTO;
import cn.callfans.social.api.config.api.service.realphone.RealPhoneService;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 真机设备 前端控制器
 *
 * @author lijingao
 */
@RestController
@RequestMapping("/social/realPhone")
public class RealPhoneController {

    @Resource
    private RealPhoneService realPhoneService;

    /**
     * 新增真机设备
     * @param realPhoneDTOs 真机设备信息
     * @return 响应结果
     */
    @PostMapping("/add")
    public AjaxResult<?> addRealPhone(@RequestBody List<RealPhoneDTO> realPhoneDTOs) {
        realPhoneService.addRealPhone(realPhoneDTOs);
        return AjaxResult.success();
    }
}
