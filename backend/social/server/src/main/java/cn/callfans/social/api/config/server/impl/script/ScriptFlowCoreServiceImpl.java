package cn.callfans.social.api.config.server.impl.script;

import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.entity.SysUsers;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.social.api.config.api.dto.script.ScriptFlowAddDTO;
import cn.callfans.social.api.config.api.dto.script.ScriptFlowDelDTO;
import cn.callfans.social.api.config.api.dto.script.ScriptFlowPageDTO;
import cn.callfans.social.api.config.api.dto.script.ScriptFlowUpdateDTO;
import cn.callfans.social.api.config.api.entities.ScriptFlow;
import cn.callfans.social.api.config.api.repository.ScriptFlowRepository;
import cn.callfans.social.api.config.api.service.script.ScriptFlowCoreService;
import cn.callfans.social.api.config.api.vo.script.ScriptFlowInfoVO;
import cn.callfans.social.api.config.api.vo.script.ScriptFlowVO;
import cn.callfans.commons.local.ISysUserService;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@Slf4j
public class ScriptFlowCoreServiceImpl implements ScriptFlowCoreService {

    @Resource
    private ScriptFlowRepository scriptFlowRepository;

    @Resource
    private ISysUserService sysUserService;

    /**
     * 分页脚本流程
     *
     * @param scriptFlowPageDTO 查询参数
     * @return 分页结果
     */
    @Override
    public Page<ScriptFlowVO> findPage(ScriptFlowPageDTO scriptFlowPageDTO) {
        LambdaQueryWrapper<ScriptFlow> queryWrapper = new LambdaQueryWrapper<>();

        if (ObjectUtil.isNotEmpty(scriptFlowPageDTO.getName())) {
            queryWrapper.like(ScriptFlow::getName, scriptFlowPageDTO.getName());
        }

        if (scriptFlowPageDTO.getStartTime() != null && scriptFlowPageDTO.getEndTime() != null) {
            queryWrapper.between(ScriptFlow::getCreateTime,
                    scriptFlowPageDTO.getStartTime(),
                    scriptFlowPageDTO.getEndTime());
        } else if (scriptFlowPageDTO.getStartTime() != null) {
            queryWrapper.ge(ScriptFlow::getCreateTime, scriptFlowPageDTO.getStartTime());
        } else if (scriptFlowPageDTO.getEndTime() != null) {
            queryWrapper.le(ScriptFlow::getCreateTime, scriptFlowPageDTO.getEndTime());
        }

        queryWrapper.orderByDesc(ScriptFlow::getCreateTime);

        Page<ScriptFlow> page = new Page<>(scriptFlowPageDTO.getCurrent(), scriptFlowPageDTO.getSize());
        Page<ScriptFlow> resultPage = (Page<ScriptFlow>) scriptFlowRepository.getService().page(page, queryWrapper);

        Page<ScriptFlowVO> voPage = new Page<>();
        voPage.setCurrent(resultPage.getCurrent());
        voPage.setSize(resultPage.getSize());
        voPage.setTotal(resultPage.getTotal());
        voPage.setPages(resultPage.getPages());

        Map<Long, String> creatorIdToNickNameMap = new HashMap<>();
        if (resultPage.getRecords() != null && !resultPage.getRecords().isEmpty()) {
            List<String> creatorIds = resultPage.getRecords().stream()
                    .map(ScriptFlow::getCreatorId)
                    .filter(ObjectUtil::isNotEmpty)
                    .distinct()
                    .toList();

            if (CollUtil.isNotEmpty(creatorIds)) {
                try {
                    SysUsers sysUsers = new SysUsers();
                    sysUsers.setUserIds(creatorIds);
                    List<SysUser> sysUserList = sysUserService.selectUser(sysUsers);
                    if (CollUtil.isNotEmpty(sysUserList)) {
                        creatorIdToNickNameMap = sysUserList.stream()
                                .collect(Collectors.toMap(
                                        SysUser::getUserId,
                                        user -> ObjectUtil.isNotEmpty(user.getNickName()) ? user.getNickName() : user.getUserName(),
                                        (v1, v2) -> v1
                                ));
                    }
                } catch (Exception e) {
                    log.error("查询创建人信息失败: {}", e.getMessage());
                }
            }

            final Map<Long, String> finalCreatorIdToNickNameMap = creatorIdToNickNameMap;
            voPage.setRecords(resultPage.getRecords().stream()
                    .map(scriptFlow -> convertToVO(scriptFlow, finalCreatorIdToNickNameMap))
                    .toList());
        }

        return voPage;
    }

    private ScriptFlowVO convertToVO(ScriptFlow scriptFlow, Map<Long, String> creatorIdToNickNameMap) {
        ScriptFlowVO vo = new ScriptFlowVO();
        BeanUtil.copyProperties(scriptFlow, vo);
        if (ObjectUtil.isNotEmpty(scriptFlow.getCreatorId())) {
            vo.setDeveloper(creatorIdToNickNameMap.getOrDefault(Long.valueOf(scriptFlow.getCreatorId()), scriptFlow.getCreatorId()));
        }
        return vo;
    }

    /**
     * 脚本详情
     *
     * @param id 脚本id
     * @return 脚本详情
     */
    @Override
    public ScriptFlowInfoVO detail(String id) {
        ScriptFlow scriptFlow = scriptFlowRepository.getService().getById(id);
        if (ObjectUtil.isEmpty(scriptFlow)) {
            return new ScriptFlowInfoVO();
        }
        return BeanUtil.toBean(scriptFlow, ScriptFlowInfoVO.class);
    }

    /**
     * 删除脚本
     *
     * @param dto 删除参数
     */
    @Override
    public void delete(ScriptFlowDelDTO dto) {
        List<ScriptFlow> scriptFlows = scriptFlowRepository.getService().listByIds(dto.getScriptIds());
        if (CollUtil.isEmpty(scriptFlows)) {
            throw new BusinessException(I18nUtils.getMessage("script.not.exist"));
        }
        scriptFlowRepository.getService().removeBatchByIds(dto.getScriptIds());
    }

    /**
     * 上传文件
     *
     * @param file 文件
     * @return 文件路径
     */
    @Override
    public String uploadFile(MultipartFile file) {
        // 校验python文件
        if (!Objects.requireNonNull(file.getOriginalFilename()).endsWith(".py")) {
            throw new BusinessException(I18nUtils.getMessage("file.upload.error"));
        }

        // 读取文件返回内容
        try (InputStream inputStream = file.getInputStream()) {
            byte[] bytes = inputStream.readAllBytes();
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.error("读取文件失败: {}", e.getMessage());
            throw new BusinessException(I18nUtils.getMessage("file.read.error"));
        }
    }

    /**
     * 新增脚本
     *
     * @param dto 新增参数
     */
    @Override
    public void add(ScriptFlowAddDTO dto) {
        ScriptFlow bean = BeanUtil.toBean(dto, ScriptFlow.class);
        scriptFlowRepository.getService().save(bean);
    }

    /**
     * 编辑脚本
     *
     * @param dto 编辑参数
     */
    @Override
    public void edit(ScriptFlowUpdateDTO dto) {
        ScriptFlow bean = BeanUtil.toBean(dto, ScriptFlow.class);
        scriptFlowRepository.getService().updateById(bean);
    }

    /**
     * 下载脚本文件
     *
     * @param response 响应
     */
    @Override
    public void downloadFile(HttpServletResponse response,String id) {

    }
}
