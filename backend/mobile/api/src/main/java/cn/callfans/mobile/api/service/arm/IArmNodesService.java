package cn.callfans.mobile.api.service.arm;

import cn.callfans.commons.constants.KeyValue;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.arm.dto.PageSelectNodeDTO;
import cn.callfans.mobile.api.service.arm.param.GetNodesParam;
import cn.callfans.mobile.api.service.arm.param.ListNodeParam;
import cn.callfans.mobile.api.service.arm.param.ReloadNodeParam;
import cn.callfans.mobile.api.service.arm.param.SelectPageNodeParam;
import cn.callfans.mobile.api.service.arm.template.ArmNodeExcelModel;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author everyBody
 * @since 2023-12-23
 */
public interface IArmNodesService extends IService<ArmNodes> {

    /**
     * 更新节点
     *
     * @param reloadNodeParam
     */
    void reload(ReloadNodeParam reloadNodeParam);

    /**
     * 重启arm服务下投屏服务
     * @param armId
     * @return
     */
    Boolean restartMappingServer(Long armId, Long nodeId);

    List<ArmNodes> listByListNodeParam(ListNodeParam listNodeParam) ;

    /**
     * 根据IP信息获取节点信息
     * @param param arm服务器信息
     * @return
     */
    List<ArmNodes> getNodesByArmIp(GetNodesParam param);

    /**
     * 更新节点下设备数量
     */
    void scanImageFromNode();

    /**
     * 临时任务，增加节点上容器数量
     * @return
     */
    List<MobileDevice> addImageNode();

    /**
     * 批量更新录入节点及设备信息
     * @param armNodeExcelModels 节点及设备信息
     * @return 成功或失败
     */
    Boolean updateNodeAndMobileBatchFromUpload(List<ArmNodeExcelModel> armNodeExcelModels);

    /**
     * 节点信息分页查询
     * @param page 分页信息
     * @param req 查询条件
     * @return 节点输出
     */
    Page<PageSelectNodeDTO> selectNodePage(IPage<PageSelectNodeDTO> page, SelectPageNodeParam req);


    /**
     * 修改节点服务器运行状态（支持批量）
     * @param operationNodes
     * @param operation
     * @return
     */
    Boolean updateNodeRunStateBatch(List<ArmNodes> operationNodes, String operation);

    /**
     * 循环链表保存
     * @param nodes
     * @return
     */
    Boolean saveLinkedBatch(ArmChipEnum chipEnum, List<ArmNodes> nodes);

    /**
     * 上线节点加入投屏循环链表
     * @param joinNodes
     * @return
     */
    List<ArmNodes> doJoinLoop(List<ArmNodes> loopNodes, List<ArmNodes> joinNodes);

    /**
     * 检查节点运行状态
     * @return
     */
    KeyValue<Integer, Integer> expireNodeStateJob();

    /**
     * 获取ARM服务器下所有节点信息
     * @param armId
     * @return
     */
    List<ArmNodes> getNodesByArmId(String armId);

    List<ArmNodeExcelModel> readExcelFile(MultipartFile file) throws IOException;

    void pushScript(ArmServer byId, List<ArmNodes> list);

    /**
     * 获取下一个可用的 nodeCode
     * 规则：查询全部 arm_node 中 node_code 集合，找 1 至最大值之间未使用的最小值
     * 若没有则使用最大值加 1
     * @return 下一个可用的 nodeCode
     */
    Integer getNextAvailableNodeCode();

    /**
     * 同步云机服务器下的节点与云机设备信息。
     * <p>
     * 云机（chipCode = CLOUD_PHONE）没有 BMC，节点（板卡）来自云 IaaS 开放平台，
     * 一块板卡对应一条 {@code mobile_arm_node} 记录，板卡下的云机落到 {@code mobile_device}。
     * 重复调用只更新不新增。
     *
     * @param armId 云机服务器 ID
     */
    void syncCloudPhoneNodes(Long armId);
}
