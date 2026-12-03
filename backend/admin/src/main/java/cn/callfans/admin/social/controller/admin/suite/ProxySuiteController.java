package cn.callfans.admin.social.controller.admin.suite;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO;
import cn.callfans.social.api.config.api.service.suite.ProxySuiteCoreService;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 代理分组关联 前端控制器
 *
 * @author lijingao
 */
@RestController
@RequestMapping("/social/proxy-suite")
public class ProxySuiteController {

    @Resource
    private ProxySuiteCoreService proxySuiteCoreService;

    /**
     * 增加代理到分组
     *
     * @param dto 代理与分组的更新参数
     * @return 操作结果
     */
    @PostMapping("/add")
    public AjaxResult<String> addAccountToSuite(@RequestBody SuiteUpdDTO dto) {
        return AjaxResult.success(proxySuiteCoreService.addSuiteAcc(dto));
    }

    /**
     * 全量更新分组下的代理信息
     * <p>
     * 语义：<b>先全量物理删除</b> {@code dto.suiteId} 分组下所有代理关系，
     * 再<b>全量新增</b> {@code dto.proxyIds} 给出的代理关系。
     * 与 {@link #addAccountToSuite} 的差异：本接口<b>不更新</b>分组基础信息，
     * 仅替换分组下的代理成员。
     * <p>
     * 入参约束：{@code suiteId} 必传；{@code proxyIds} 为空/null 时不做任何操作
     * （既不删除原成员，也不新增）；本接口忽略 {@code suiteName / suiteDesc}。
     *
     * @param dto 更新代理信息（{@code suiteId} 必传）
     * @return 分组id
     */
    @PostMapping("/update")
    public AjaxResult<String> updateAccountToSuite(@RequestBody SuiteUpdDTO dto) {
        return AjaxResult.success(proxySuiteCoreService.updateSuiteAcc(dto));
    }
}
