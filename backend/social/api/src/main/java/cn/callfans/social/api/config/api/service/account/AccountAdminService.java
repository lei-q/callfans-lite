package cn.callfans.social.api.config.api.service.account;

import cn.callfans.social.api.config.api.dto.account.*;
import cn.callfans.social.api.config.api.vo.AccountTagVO;
import cn.callfans.social.api.config.api.vo.AccountVO;
import cn.callfans.social.api.config.api.vo.account.reverseVO;
import cn.callfans.commons.aspectj.DataScopeParams;
import cn.callfans.social.api.config.api.entities.Account;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import java.util.List;


public interface AccountAdminService {

    String accountUpload(AccountDTO accountDTO);

    IPage<AccountVO> accountList(AccountQueryDTO accountQueryDTO);

    boolean accountUpload(List<AccountDTO> dtos);

    /**
     * 重新登录
     *
     * @param account
     * @return
     */
    boolean loginAgain(Account account);

    /**
     * 初次登录作业
     *
     * @param dtos
     */
    void delayQueue(List<AccountDTO> dtos);

    /**
     * 判断账号是否存在
     *
     * @param id      账号主键
     * @param account 账号
     * @param appName 应用类型
     * @return true 校验通过 false 校验失败
     */
    boolean isAccountExist(String id, String account, String appName);

    List<Long> accountAll4Id(AccountQueryDTO accountQueryDTO, DataScopeParams asp);

    reverseVO reverse(ReverseDTO dto);

    /**
     * 锁定账号
     *
     * @param dto 锁定账号参数
     */
    void lockAccount(AccountLockDTO dto);

    /**
     * 批量删除账号
     *
     * @param dto 删除账号参数
     */
    void delAccounts(AccountDelDTO dto);

    /**
     * 批量解绑
     * @param dto 解绑参数
     */
    void batchUnbind(AccountBatchUnbindDTO dto);

    /**
     * 批量解绑
     * @param dto 解绑参数
     */
    void batchUnbindByProxyOrAccount(BatchUnbindDTO dto);

    /**
     * 添加标签
     * @param dto 批量添加标签参数
     */
    String addTag(AccountTagDTO dto);

    /**
     * 编辑标签
     * @param dto 编辑标签参数
     */
    void editTag(AccountTagUpdateDTO dto);

    /**
     * 批量删除标签
     * @param dto 批量删除标签参数
     */
    void delTag(AccountTagDelDTO dto);

    /**
     * 查询标签
     * @param dto 查询标签参数
     * @return 标签列表
     */
    List<AccountTagVO> queryTags(AccountTagQueryDTO dto);
}
