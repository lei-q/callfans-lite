package cn.callfans.admin.lite.platform.system;

import cn.callfans.admin.social.controller.admin.allocation.UserNetworkController;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.allocation.AllocationNetworkDTO;
import cn.callfans.social.api.config.api.dto.allocation.NetworkUserDTO;
import cn.callfans.social.api.config.api.dto.allocation.UserContainerDTO;
import cn.callfans.social.api.config.api.dto.allocation.UserNetworkPageDTO;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Platform「代理管理」（代理 ↔ 系统用户）：路径与 platform 的 {@code /allocation/network/**} 一致，复用本机的代理分配逻辑。 */
@RestController
@RequestMapping("/platform/allocation/network")
public class PlatformNetworkAllocationController {
    private final UserNetworkController networks;

    public PlatformNetworkAllocationController(UserNetworkController networks) {
        this.networks = networks;
    }

    @PostMapping("/page")
    public AjaxResult<?> page(@RequestBody UserNetworkPageDTO dto) {
        return networks.page(dto);
    }

    @PostMapping("/allocate")
    public AjaxResult<?> allocate(@RequestBody AllocationNetworkDTO dto) {
        return networks.allocation(dto);
    }

    @PostMapping("/user/list")
    public AjaxResult<?> userNetworks(@RequestBody UserContainerDTO dto) {
        return networks.queryUserNetworkList(dto);
    }

    @PostMapping("/list")
    public AjaxResult<?> networkUsers(@RequestBody NetworkUserDTO dto) {
        return networks.queryNetworkUserList(dto);
    }
}
