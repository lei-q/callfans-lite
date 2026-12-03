package cn.callfans.admin.social.controller.admin.allocation;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.allocation.AllocationNetworkDTO;
import cn.callfans.social.api.config.api.dto.allocation.NetworkUserDTO;
import cn.callfans.social.api.config.api.dto.allocation.UserContainerDTO;
import cn.callfans.social.api.config.api.dto.allocation.UserNetworkPageDTO;
import cn.callfans.social.api.config.api.service.allocation.UserNetworkCoreService;
import cn.callfans.social.api.config.api.vo.allocation.ContainerUserVO;
import cn.callfans.social.api.config.api.vo.allocation.NetworkVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


/**
 * 用户分配网络前端控制器
 *
 * @author lijingao
 */
@RestController
@RequestMapping("/social/allocation/network")
public class UserNetworkController {

    @Resource
    private UserNetworkCoreService userNetworkCoreService;

    /**
     * 网络分配分页
     *
     * @param dto 网络分配分页查询参数
     * @return 代理分页结果
     */
    @PostMapping("/page")
    public AjaxResult<Page<NetworkVO>> page(@RequestBody UserNetworkPageDTO dto) {
        Page<NetworkVO> page = userNetworkCoreService.page(dto);
        return AjaxResult.success(page);
    }

    /**
     * 分配网络
     *
     * @param dto 网络分配参数
     * @return 操作结果
     */
    @PostMapping("/allocate")
    public AjaxResult<?> allocation(@RequestBody AllocationNetworkDTO dto) {
        userNetworkCoreService.allocation(dto);
        return AjaxResult.success();
    }

    /**
     * 根据用户id查询代理列表
     *
     * @param dto 用户容器查询参数
     * @return 代理分页结果
     */
    @PostMapping("/user/list")
    public AjaxResult<Page<NetworkVO>> queryUserNetworkList(@RequestBody UserContainerDTO dto) {
        Page<NetworkVO> page = userNetworkCoreService.queryUserNetworkList(dto);
        return AjaxResult.success(page);
    }

    /**
     * 根据代理id查询用户列表
     *
     * @param dto 网络用户查询参数
     * @return 用户分页结果
     */
    @PostMapping("/list")
    public AjaxResult<Page<ContainerUserVO>> queryNetworkUserList(@RequestBody NetworkUserDTO dto) {
        Page<ContainerUserVO> page = userNetworkCoreService.queryNetworkUserList(dto);
        return AjaxResult.success(page);
    }
}
