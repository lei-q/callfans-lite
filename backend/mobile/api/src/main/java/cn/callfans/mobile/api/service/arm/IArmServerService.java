package cn.callfans.mobile.api.service.arm;

import cn.callfans.commons.constants.KeyValue;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.service.arm.dto.ArmListDTO;
import cn.callfans.mobile.api.service.arm.dto.PageSelectArmDTO;
import cn.callfans.mobile.api.service.arm.param.PageSelectArmParam;
import cn.callfans.mobile.api.service.arm.param.UpdateArmParam;
import cn.callfans.mobile.api.service.arm.template.ArmExcelModel;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * <p>
 *  ARM服务类
 * </p>
 *
 * @author everyBody
 * @since 2023-12-20
 */
public interface IArmServerService extends IService<ArmServer> {
    /**
     * 获取服务器分页信息
     * @param page
     * @param param
     * @return
     */
    Page<PageSelectArmDTO> selectPage(IPage<PageSelectArmDTO> page, PageSelectArmParam param);

    /**
     * 新增或修改arm服务器
     * @param param
     * @return
     */
    Long addOrEditArmInfo(UpdateArmParam param);

    /**
     * 根据服务器ID删除本地服务器记录
     * @param armId
     * @return
     */
    Boolean delArmServerById(String armId);

    /**
     * 通过Excel批量插入arm服务器信息
     * @param armModels
     * @return
     */
    String doImportArmInfoByList(List<ArmServer> armModels);

    /**
     * 服务器运行状态检查
     * @return
     */
    KeyValue<Integer, Integer> expireArmStateJob();


    /**
     * 获取全部arm服务器
     * @return
     */
    List<ArmListDTO> all(String armIp);

    List<ArmExcelModel> readExcelFile(MultipartFile file) throws IOException;
}
