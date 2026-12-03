package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.dto.appllication.ApplicationDTO;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationManagementAddOrUpdateDTO;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationManagementDTO;
import cn.callfans.social.api.config.api.vo.app.ApplicationManagementVO;
import cn.callfans.social.api.config.api.vo.app.ApplicationTypeVO;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import cn.callfans.social.api.config.api.entities.ResultResp;
import cn.callfans.social.api.config.api.vo.app.appInfoVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.servlet.http.HttpServletRequest;

import java.io.IOException;
import java.util.List;
import java.util.Map;


public interface IApplicationManagementService extends IService<ApplicationManagement> {

    /**
     * 保存
     *
     * @param applicationManagementAddDTO 保存条件
     */
    void save(ApplicationManagementAddOrUpdateDTO applicationManagementAddDTO, HttpServletRequest request);

    /**
     * 删除
     *
     * @param checkIds
     */
    void delete(List<Long> checkIds,HttpServletRequest request);

    /**
     * 更新应用管理
     *
     * @param applicationManagementAddOrUpdateDTO 更新条件
     */
    void update(ApplicationManagementAddOrUpdateDTO applicationManagementAddOrUpdateDTO, HttpServletRequest request);

    /**
     * 查询应用管理
     *
     * @param applicationManagementDTO
     * @return
     */
    Page<ApplicationManagementVO> findPage(ApplicationManagementDTO applicationManagementDTO);

    /**
     * 获取脚本
     */
    List<ResultResp> getScript();

    /**
     * 更新状态
     *
     * @param id
     */
    void updateStatus(Long id, Integer status,HttpServletRequest request);

    /**
     * 获取应用类型
     *
     * @param applicationDTO
     * @return
     */
    List<ApplicationTypeVO> getAppType(ApplicationDTO applicationDTO);

    /**
     * 获取应用类型 list
     *
     * @param applicationDTO
     * @return 按 applicationManagementId 分组的应用类型列表
     */
    Map<Long, List<ApplicationTypeVO>> listAppType(ApplicationDTO applicationDTO);

    /**
     * 根据id获取应用信息
     * @param id
     * @return
     */
    ApplicationManagementVO getAppById(String id);

    /**
     * 获取用户菜单应用
     * @return 菜单应用
     */
    Page<appInfoVO> getUserMenuApp(Long current, Long size);

    /**
     * 检查并安装callclaw
     * @param deviceIp
     * @return 返回tcp端口
     */
    String buildAndInitDefaultApp(String deviceIp) throws IOException;
}
