package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.dto.account.AccountUserInfoDTO;
import cn.callfans.social.api.config.api.dto.account.AccountUserInfoUpdateDTO;
import cn.callfans.social.api.config.api.vo.AccountUserInfoVO;
import cn.callfans.social.api.config.api.entities.AccountUserInfo;
import com.baomidou.mybatisplus.extension.service.IService;

public interface IAccountUserInfoService extends IService<AccountUserInfo> {
    /**
     * 用户信息同步
     * @param accountUserInfoDTO 请求参数
     * @return 结果
     */
    void syncUserInfo(AccountUserInfoDTO accountUserInfoDTO);

    /**
     * 用户信息修改
     * @param accountUserInfoUpdateDTO 请求参数
     */
    void updateAccountInfo(AccountUserInfoUpdateDTO accountUserInfoUpdateDTO);

    /**
     * 根据id查询用户信息
     * @param id 账号id
     * @return 结果
     */
    AccountUserInfoVO getAccountUserInfo(String id);
}
