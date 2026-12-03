package cn.callfans.social.api.config.api.service.suite;

import cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO;

public interface ProxySuiteCoreService {
    /**
     * 增加代理信息到分组
     *
     * @param dto 新增代理信息
     * @return 分组id
     */
    String addSuiteAcc(SuiteUpdDTO dto);

    /**
     * 全量更新分组下的代理信息
     * <p>
     * 语义：<b>先全量物理删除</b> {@code suiteId} 下所有代理分组关系，
     * 再<b>全量新增</b> {@code dto.proxyIds} 给出的代理分组关系。
     * 与 {@link #addSuiteAcc(SuiteUpdDTO)} 的差异：本方法 <b>不更新</b> 分组基础信息
     * （{@code suiteName / suiteDesc / amount}），仅替换分组下的代理成员。
     * <p>
     * 入参约束：{@code dto.suiteId} 必传（更新已存在的分组），{@code dto.proxyIds} 为空/null 时
     * 不做任何操作（既不删除原成员，也不新增），直接返回 {@code suiteId}。
     *
     * @param dto 更新代理信息
     * @return 分组id
     */
    String updateSuiteAcc(SuiteUpdDTO dto);
}
