package cn.callfans.social.api.config.server.impl.suite;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.enums.SuiteTypeEnum;
import cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO;
import cn.callfans.social.api.config.api.repository.MobileSuiteRepository;
import cn.callfans.social.api.config.api.repository.ProxySuiteRepository;
import cn.callfans.social.api.config.api.service.suite.ProxySuiteCoreService;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import cn.callfans.social.api.config.api.entities.ProxySuite;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;


@Service
@DS(DB.CS)

public class ProxySuiteCoreServiceImpl implements ProxySuiteCoreService {

    @Resource
    private MobileSuiteRepository mobileSuiteRepository;

    @Resource
    private ProxySuiteRepository proxySuiteRepository;

    @Resource
    private MessageSource messageSource;

    /**
     * 增加代理信息到分组
     * <p>
     * 一个代理可以属于多个分组，本方法只负责把这些代理<b>追加</b>到目标分组，
     * 不会把代理从它已归属的其它分组中摘除。
     *
     * @param dto 新增代理信息
     * @return 分组id
     */
    @Override
    public String addSuiteAcc(SuiteUpdDTO dto) {
        String suiteId;
        // 1. 保存/更新分组基础信息
        if (StrUtil.isNotBlank(dto.getSuiteId())) {
            suiteId = dto.getSuiteId();
            MobileSuite suite = mobileSuiteRepository.getService().getById(dto.getSuiteId());
            if (Objects.isNull(suite)) {
                String message = messageSource.getMessage("suite.info.not.exists",
                        null, "分组信息不存在", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            suite.setSuiteName(dto.getSuiteName());
            suite.setSuiteDesc(dto.getSuiteDesc());
            mobileSuiteRepository.updateById(suite);
        } else {
            MobileSuite suite = new MobileSuite().setSuiteName(dto.getSuiteName())
                    .setSuiteDesc(dto.getSuiteDesc()).setSuiteType(SuiteTypeEnum.Proxy)
                    .setAmount(0);
            mobileSuiteRepository.save(suite);
            suiteId = suite.getId().toString();
        }

        // 2. 处理代理分组关系（一个代理可属于多个分组，加入只追加，不摘除其它分组）
        if (null != dto.getProxyIds() && !dto.getProxyIds().isEmpty()) {
            List<Long> proxyIds = dto.getProxyIds().stream()
                    .map(Long::valueOf)
                    .toList();
            Long currentSuiteId = Long.valueOf(suiteId);
            // 只清理当前分组下这些代理的旧关系，避免把代理从其它分组中摘除
            LambdaQueryWrapper<ProxySuite> removeOldWrapper = Wrappers.lambdaQuery(ProxySuite.class)
                    .eq(ProxySuite::getSuiteId, currentSuiteId)
                    .in(ProxySuite::getProxyId, proxyIds);
            proxySuiteRepository.getService().remove(removeOldWrapper);
            List<ProxySuite> saveList = new ArrayList<>();
            for (Long proxyId : proxyIds) {
                ProxySuite relation = new ProxySuite();
                relation.setSuiteId(currentSuiteId);
                relation.setProxyId(proxyId);
                saveList.add(relation);
            }
            proxySuiteRepository.saveBatch(saveList);
        }

        // 3. 同步分组成员数量（加入是追加语义，amount 按实际成员数刷新）
        refreshSuiteAmount(Long.valueOf(suiteId));

        return suiteId;
    }

    /**
     * 按实际成员数刷新分组的 amount 字段
     *
     * @param suiteId 分组id
     */
    private void refreshSuiteAmount(Long suiteId) {
        long count = proxySuiteRepository.getService().count(
                Wrappers.lambdaQuery(ProxySuite.class).eq(ProxySuite::getSuiteId, suiteId));
        MobileSuite suite = mobileSuiteRepository.getService().getById(suiteId);
        if (Objects.nonNull(suite)) {
            suite.setAmount((int) count);
            mobileSuiteRepository.updateById(suite);
        }
    }

    /**
     * 全量更新分组下的代理信息
     * <p>
     * 流程（事务内）：
     * <ol>
     *     <li>校验 {@code dto.suiteId} 非空 + 分组存在</li>
     *     <li>{@code dto.proxyIds} 为空/null → 直接返回 {@code suiteId}，不做任何删除/新增操作</li>
     *     <li>否则：<b>全量物理删除</b> {@code suiteId} 下所有 {@code social_proxy_suite_org} 关系行
     *         （{@code ProxySuite} 实体无 {@code @TableLogic}，{@code remove()} 即物理 DELETE）</li>
     *     <li>全量插入新关系行 + 同步更新分组 {@code amount} 字段</li>
     * </ol>
     * <p>
     * 与 {@link #addSuiteAcc(SuiteUpdDTO)} 区别：
     * <ul>
     *     <li>{@code addSuiteAcc} 会同时 upsert 分组基础信息（{@code suiteName / suiteDesc / amount}），
     *         本方法<b>不</b>更新这些字段（保持"只换成员"语义）</li>
     *     <li>{@code addSuiteAcc} 删除的是"这个分组下这些代理的旧关系"（按 {@code suiteId + proxyId} 删），
     *         本方法删除的是"这个分组下的所有代理关系"（按 {@code suiteId} 删）</li>
     * </ul>
     */
    @Override
    public String updateSuiteAcc(SuiteUpdDTO dto) {
        if (dto == null || StrUtil.isBlank(dto.getSuiteId())) {
            String message = messageSource.getMessage("suite.id.required",
                    null, "分组ID不可为空", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        Long currentSuiteId = Long.valueOf(dto.getSuiteId());
        MobileSuite suite = mobileSuiteRepository.getService().getById(currentSuiteId);
        if (Objects.isNull(suite)) {
            String message = messageSource.getMessage("suite.info.not.exists",
                    null, "分组信息不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // proxyIds 为空/null 时不做任何操作（按用户需求：不删除原成员,也不新增）
        if (dto.getProxyIds() == null || dto.getProxyIds().isEmpty()) {
            return dto.getSuiteId();
        }

        // 1) 全量物理删除：该分组下所有代理分组关系（ProxySuite 实体无 @TableLogic,remove() 即物理 DELETE）
        LambdaQueryWrapper<ProxySuite> removeAllWrapper = Wrappers.lambdaQuery(ProxySuite.class)
                .eq(ProxySuite::getSuiteId, currentSuiteId);
        proxySuiteRepository.getService().remove(removeAllWrapper);

        // 2) 全量新增：插入入参 proxyIds 给出的所有代理关系行
        List<Long> proxyIds = dto.getProxyIds().stream()
                .map(Long::valueOf)
                .toList();
        List<ProxySuite> saveList = new ArrayList<>(proxyIds.size());
        for (Long proxyId : proxyIds) {
            ProxySuite relation = new ProxySuite();
            relation.setSuiteId(currentSuiteId);
            relation.setProxyId(proxyId);
            saveList.add(relation);
        }
        proxySuiteRepository.saveBatch(saveList);
        // 同步更新分组成员数量(amount),保持与 addSuiteAcc 一致的行为
        suite.setAmount(proxyIds.size());
        mobileSuiteRepository.updateById(suite);

        return dto.getSuiteId();
    }
}
