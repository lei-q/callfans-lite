package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO;
import cn.callfans.social.api.config.api.entities.AccountSuiteOrg;

import java.util.List;

/**
 * @描述：账号分组相关接口
 * @創建人： Harman/Kardon
 * @創建時間：2025年02月26日 15:38
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public interface AccountSuiteRepository extends BaseRepository<AccountSuiteOrg> {

    /**
     * 更新账号分组信息
     * @param dto
     * @return
     */
    String updateAccSuite(SuiteUpdDTO dto);

    /**
     * 批量删除账号分组信息
     * @param suiteIds
     * @return
     */
    Boolean removeSuiteAccByIds(List<String> suiteIds);

    /**
     * 新增账号分组接口
     * @param dto
     * @return
     */
    String addSuiteAcc(SuiteUpdDTO dto);

    /**
     * 同步账号的分组归属（全量覆盖）
     * <p>
     * 目标分组之外的归属关系会被清理，目标分组中已存在的关系保持不变。
     *
     * @param accountId  账号编号
     * @param suiteIds   目标分组编号集合
     * @param suiteNames 目标分组名称集合，与分组编号按下标一一对应
     */
    void syncAccountSuites(String accountId, List<String> suiteIds, List<String> suiteNames);


}
