package cn.callfans.social.api.config.api.service.account;

import cn.callfans.social.api.config.api.dto.account.*;
import cn.callfans.social.api.config.api.vo.AccountTagVO;
import cn.callfans.social.api.config.api.vo.AccountVO;
import cn.callfans.social.api.config.api.vo.account.AccountDeviceAccountVO;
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
     * RPA 登录作业终态回调：按 RPA 作业编号定位仍处于「登录中」的账号并落库登录状态。
     * <p>
     * 幂等：只更新 {@code login_status = BE_LOGIN} 的记录，已终态（已登录/登录失败）的账号跳过，
     * 因此重复回调、回调与轮询并发都安全。
     * <p>
     * RPA 平台无 token，该入口由匿名接口调用；jobId 不存在时静默返回，不向调用方泄露内部状态。
     *
     * @param dto 回调请求
     */
    void loginStatusCallback(LoginStatusCallbackDTO dto);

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

    /**
     * 按设备 ID 批量 + 应用 ID 查询绑定的账号信息（登录任务回填用）。
     * <p>
     * 过滤口径与 {@code accountList} 一致：非管理员只能查「自己创建」或「user_account 绑定给自己」的账号；
     * 未命中/无权限的设备不出现在结果里，全部未命中返回空 List。
     *
     * @param dto 设备 ID 列表 + 应用 ID
     * @return 命中的设备账号记录（按 update_time 倒序）
     */
    List<AccountDeviceAccountVO> accountListByDevice(AccountDeviceQueryDTO dto);
}
