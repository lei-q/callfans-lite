package cn.callfans.social.api.config.api.service.allocation;

import cn.callfans.social.api.config.api.dto.allocation.NetworkUserDTO;
import cn.callfans.social.api.config.api.dto.allocation.AllocationNetworkDTO;
import cn.callfans.social.api.config.api.dto.allocation.UserContainerDTO;
import cn.callfans.social.api.config.api.dto.allocation.UserNetworkPageDTO;
import cn.callfans.social.api.config.api.vo.allocation.ContainerUserVO;
import cn.callfans.social.api.config.api.vo.allocation.NetworkVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

public interface UserNetworkCoreService {
    /**
     * 网络分配分页
     * @param dto 参数
     * @return 分页数据
     */
    Page<NetworkVO> page(UserNetworkPageDTO dto);

    /**
     * 分配网络
     * @param dto 参数
     */
    void allocation(AllocationNetworkDTO dto);

    /**
     * 根据用户id查询代理列表
     * @param dto 参数
     * @return 代理列表
     */
    Page<NetworkVO> queryUserNetworkList(UserContainerDTO dto);

    /**
     * 根据代理id查询用户列表
     * @param dto 参数
     * @return 用户列表
     */
    Page<ContainerUserVO> queryNetworkUserList(NetworkUserDTO dto);
}
