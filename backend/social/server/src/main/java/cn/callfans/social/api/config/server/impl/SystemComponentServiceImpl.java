package cn.callfans.social.api.config.server.impl;




import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.social.api.config.api.dto.component.ComponentListDTO;
import cn.callfans.social.api.config.api.dto.component.ComponentUpdDTO;
import cn.callfans.social.api.config.api.repository.ISystemComponentRepository;
import cn.callfans.social.api.config.api.vo.component.ComponentDetailVo;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.SystemComponent;
import cn.callfans.social.api.config.server.mapper.SystemComponentMapper;
import cn.callfans.social.api.config.api.service.ISystemComponentService;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.List;
import java.util.Objects;

/**
 * <p>
 * 系统组件 服务实现类
 * </p>
 *
 * @author zhuyakang
 * @since 2025-05-23
 */
@Service
@DS(DB.CS)

public class SystemComponentServiceImpl extends ServiceImpl<SystemComponentMapper, SystemComponent> implements ISystemComponentService {

    private static final Logger logger = LoggerFactory.getLogger(SystemComponentServiceImpl.class);

    @Resource
    private ISystemComponentRepository componentRepository;

    @Resource
    private MessageSource messageSource;

    @Override
    public List<SystemComponent> getSystemComponents(ComponentListDTO componentType) {
        return this.baseMapper.selectList(Wrappers.<SystemComponent>lambdaQuery().like(StrUtil.isNotEmpty(componentType.getComponentName()),
                SystemComponent::getComponentName, componentType.getComponentName())
                .eq(StrUtil.isNotEmpty(componentType.getComponentType()), SystemComponent::getComponentType, componentType.getComponentType()));
    }


    @Override
    public String addOrEditSystemComponent(ComponentUpdDTO updDto) {
        String componentId;
        if (StrUtil.isBlank(updDto.getComponentId())) {
            // 组件名唯一性校验
            if (componentRepository.getService().exists(Wrappers.<SystemComponent>lambdaQuery()
                    .eq(SystemComponent::getComponentName, updDto.getComponentName()))) {
                String message = messageSource.getMessage("component.name.duplicate",
                        null, "组件名称重复", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            // 新增组件信息
            SystemComponent bean = PropertyUtils.copy(updDto, SystemComponent.class);
            componentRepository.save(bean);
            componentId =  bean.getId().toString();
        } else {
            // 编辑
            componentId = updDto.getComponentId();
            // 组件名唯一性校验
            SystemComponent componentCon = componentRepository.getService().getOne(Wrappers.<SystemComponent>lambdaQuery()
                    .eq(SystemComponent::getComponentName, updDto.getComponentName()));
            if (Objects.nonNull(componentCon) && !componentId.equals(componentCon.getId().toString())) {
                String message = messageSource.getMessage("component.name.duplicate",
                        null, "组件名称重复", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            componentCon = componentRepository.getService().getById(componentId);
            if (Objects.isNull(componentCon)) {
                String message = messageSource.getMessage("original.component.info.not.exists",
                        null, "原组件信息不存在", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            SystemComponent component = PropertyUtils.copy(updDto, SystemComponent.class);
            component.setId(Long.valueOf(componentId));
            componentRepository.updateById(component);
        }
        return componentId;
    }

    @Override
    public Boolean deleteSystemComponentById(String componentId) {
        SystemComponent componentCon = componentRepository.getById(componentId);
        if (Objects.isNull(componentCon)) {
            String message = messageSource.getMessage("original.component.info.not.exists",
                    null, "原组件信息不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        return componentRepository.getService().removeById(componentId);
    }

    @Override
    public ComponentDetailVo detailSystemComponentById(String componentId) {
        SystemComponent componentCon = componentRepository.getById(componentId);
        if (Objects.isNull(componentCon)) {
            String message = messageSource.getMessage("original.component.info.not.exists",
                    null, "原组件信息不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        ComponentDetailVo returnInfo = PropertyUtils.copy(componentCon, ComponentDetailVo.class);
        returnInfo.setComponentId(componentId);
        return returnInfo;
    }
}
