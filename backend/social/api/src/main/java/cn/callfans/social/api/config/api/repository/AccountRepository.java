package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.dto.account.AccountDTO;
import cn.callfans.social.api.config.api.dto.account.AccountUpdateDTO;
import cn.callfans.social.api.config.api.entities.Account;

import java.util.List;

/**
 * @author lay
 */
public interface AccountRepository extends BaseRepository<Account>{


    boolean accountUpload(List<AccountDTO> accountDTOS);

    List<Account> listAccounts(List<String> accountIds);

    /**
     * 按设备集合查绑定账号：用于板卡级统计（同一块板卡上所有设备的账号都要参与负载计算）。
     *
     * @param deviceIds 设备编号集合
     * @return 绑定在这些设备上的账号
     */
    List<Account> listAccountsByDeviceIds(List<String> deviceIds);

    void unbindAccount(Account account);

    String addOrUpdateAccount(AccountUpdateDTO accountDTO);

}
