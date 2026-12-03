package cn.callfans.admin.mobile.controller.admin.operator;

import cn.callfans.admin.mobile.controller.admin.operator.resp.GetOperatorListResp;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.mobile.api.entities.MobileOperator;
import cn.callfans.mobile.api.service.operator.IMobileOperatorService;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.hutool.core.bean.BeanUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static cn.callfans.commons.core.domain.AjaxResult.success;

/**
 * 运营商
 *
 * @author leiqiang
 */
@Slf4j
@RestController
@RequestMapping("/mcc/api/operator")
public class OperatorController {


    @Resource
    private IMobileOperatorService mobileOperatorService;


    /**
     * 获取运营商列表
     *
     * @return 运营商列表(含中英名拼接)
     */
    @GetMapping("/list")
    public AjaxResult<List<GetOperatorListResp>> listOperator() {
        List<MobileOperator> allOperator = mobileOperatorService.list();
        List<GetOperatorListResp> result = PropertyUtils.toBean(allOperator, GetOperatorListResp.class);
        result.forEach(operator -> {
            operator.setAllName(operator.getOperatorZhName().concat("-").concat(operator.getOperatorEnName()));
        });
        return success(result);
    }
}
