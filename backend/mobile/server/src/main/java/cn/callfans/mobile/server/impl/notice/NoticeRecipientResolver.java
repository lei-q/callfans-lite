package cn.callfans.mobile.server.impl.notice;

import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeOwnerMapper;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;

/**
 * 站内通知收件人解析。
 *
 * <p>S2 先覆盖账号/任务/计划三类归属，解析不到时回退管理员；
 * 设备→分组→用户的完整组织链在后续接入组织服务时替换本类即可。</p>
 */
@Component
public class NoticeRecipientResolver {

    static final Set<String> ASSIGNED_ASSET_TYPES = Set.of("account", "device", "proxy");

    @Resource
    private NoticeOwnerMapper ownerMapper;

    @Value("${notice.admin-user-id:1}")
    private String adminUserId;

    boolean isSystemAdmin(String userId) {
        try {
            return SecurityUtils.isAdmin(Long.valueOf(userId));
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** 通知收件记录只证明曾收到，查询时再按业务列表使用的归属规则裁剪。 */
    Map<String, Set<String>> currentAssets(String userId, Map<String, Set<String>> candidates) {
        if (isSystemAdmin(userId)) return Map.of();
        Map<String, Set<String>> allowed = new HashMap<>();
        for (String type : ASSIGNED_ASSET_TYPES) {
            Set<String> ids = candidates.getOrDefault(type, Set.of());
            List<String> found = ids.isEmpty() ? List.of() : switch (type) {
                case "account" -> ownerMapper.selectVisibleAccounts(userId, ids);
                case "device" -> ownerMapper.selectVisibleDevices(userId, ids);
                case "proxy" -> ownerMapper.selectVisibleProxies(userId, ids);
                default -> List.of();
            };
            allowed.put(type, Set.copyOf(found));
        }
        return allowed;
    }

    public List<String> resolve(NoticeReportParam param) {
        if (param.getTargetUserIds() != null && !param.getTargetUserIds().isEmpty()) {
            return sanitize(param.getTargetUserIds());
        }

        Set<String> users = new LinkedHashSet<>();
        String owner = null;
        String bizType = StringUtils.defaultString(param.getBizType());
        String bizId = param.getBizId();

        if (StringUtils.isNotBlank(bizId)) {
            if ("account".equalsIgnoreCase(bizType)) {
                // 优先用账号实际分配到的用户，未分配时回退创建人
                users.addAll(ownerMapper.selectAccountUsers(bizId));
                if (users.isEmpty()) {
                    owner = ownerMapper.selectAccountOwner(bizId);
                }
                if (StringUtils.isBlank(owner) && users.isEmpty()) {
                    owner = ownerMapper.selectAccountSuiteOwner(bizId);
                }
                if (StringUtils.isBlank(owner) && users.isEmpty()) {
                    owner = ownerMapper.selectAccountDeviceOwner(bizId);
                }
            } else if ("task".equalsIgnoreCase(bizType)) {
                owner = ownerMapper.selectTaskOwner(bizId);
            } else if ("plan".equalsIgnoreCase(bizType)) {
                owner = ownerMapper.selectPlanOwner(bizId);
            } else if ("device".equalsIgnoreCase(bizType)) {
                owner = ownerMapper.selectDeviceOwner(bizId);
            }
        }

        if (StringUtils.isNotBlank(owner)) {
            users.add(owner);
        }
        // 容量/到期只给管理员；其余找不到归属时也回退管理员，避免静默丢失
        if ("N5".equalsIgnoreCase(param.getNoticeType()) || users.isEmpty()) {
            users.add(adminUserId);
        }
        return new ArrayList<>(users);
    }

    private List<String> sanitize(List<String> users) {
        Set<String> result = new LinkedHashSet<>();
        for (String user : users) {
            if (StringUtils.isNotBlank(user)) result.add(user);
        }
        if (result.isEmpty()) result.add(adminUserId);
        return new ArrayList<>(result);
    }
}
