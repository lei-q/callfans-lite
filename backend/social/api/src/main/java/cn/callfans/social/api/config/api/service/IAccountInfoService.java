package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.dto.account.AccountInfoPageDto;
import cn.callfans.social.api.config.api.dto.account.AccountInfoSyncCancelDTO;
import cn.callfans.social.api.config.api.vo.AccountInfoVO;
import cn.callfans.social.api.config.api.entities.AccountInfo;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

public interface IAccountInfoService extends IService<AccountInfo> {
    /**
     * 账号信息同步分页查询
     * @param accountInfoPageDto 分页查询参数
     * @return 结果
     */
    Page<AccountInfoVO> findPage(AccountInfoPageDto accountInfoPageDto);

    /**
     * 删除账号信息
     * @param ids 账号信息id集合
     */
    void deleteAccountInfo(List<String> ids);

    /**
     * 取消任务
     * @param accountInfoSyncCancelDTO 取消任务
     */
    void cancelTask(AccountInfoSyncCancelDTO accountInfoSyncCancelDTO);
}
