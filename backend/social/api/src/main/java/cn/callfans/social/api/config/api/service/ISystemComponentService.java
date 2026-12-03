package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.dto.component.ComponentListDTO;
import cn.callfans.social.api.config.api.dto.component.ComponentUpdDTO;
import cn.callfans.social.api.config.api.vo.component.ComponentDetailVo;
import cn.callfans.social.api.config.api.entities.SystemComponent;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

/**
 * <p>
 * 系统组件 服务类
 * </p>
 *
 * @author zhuyakang
 * @since 2025-05-23
 */
public interface ISystemComponentService extends IService<SystemComponent> {

    /**
     * 获取组件列表
     * @param componentDto
     * @return
     */
    List<SystemComponent> getSystemComponents(ComponentListDTO componentDto);

    /**
     * 新增或编辑组件信息
     * @param systemComponent
     * @return
     */
    String addOrEditSystemComponent(ComponentUpdDTO systemComponent);

    /**
     * 根据ID删除组件信息
     * @param id
     * @return
     */
    Boolean deleteSystemComponentById(String id);

    /**
     * 根据ID获取组件详情
     * @param id
     * @return
     */
    ComponentDetailVo detailSystemComponentById(String id);
}
