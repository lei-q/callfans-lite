package cn.callfans.social.api.config.server.impl.dispatch.record;

import cn.callfans.social.api.config.api.entities.DispatchCommentRecord;
import cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchCommentRecordRepository;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.apache.ibatis.builder.MapperBuilderAssistant;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 内存版评论派单记录库：解释 MyBatis-Plus Wrapper 的 SQL 片段（=、IN、IS NULL、ORDER BY、LIMIT 1），
 * 模拟 list / getOne / update(wrapper)（仅支持 SET status）。
 */
final class FakeCommentRecordDb {

    static {
        MapperBuilderAssistant a = new MapperBuilderAssistant(new MybatisConfiguration(), "fake-record");
        if (TableInfoHelper.getTableInfo(DispatchCommentRecord.class) == null) {
            TableInfoHelper.initTableInfo(a, DispatchCommentRecord.class);
        }
    }

    private static final Map<String, Function<DispatchCommentRecord, Object>> COLS = Map.of(
            "id", DispatchCommentRecord::getId,
            "project_id", DispatchCommentRecord::getProjectId,
            "event_id", DispatchCommentRecord::getEventId,
            "job_task_id", DispatchCommentRecord::getJobTaskId,
            "device_id", DispatchCommentRecord::getDeviceId,
            "status", DispatchCommentRecord::getStatus,
            "trigger_time", DispatchCommentRecord::getTriggerTime);

    final List<DispatchCommentRecord> rows = new ArrayList<>();
    final DispatchCommentRecordRepository repo = mock(DispatchCommentRecordRepository.class);
    /** update(wrapper) 调用次数（含未命中行的调用）。 */
    int updateCalls;
    private long seq = 1;

    @SuppressWarnings("unchecked")
    FakeCommentRecordDb() {
        IService<DispatchCommentRecord> svc = mock(IService.class);
        when(repo.getService()).thenReturn(svc);
        when(svc.list(any(Wrapper.class))).thenAnswer(inv -> query(inv.getArgument(0)));
        when(svc.getOne(any(Wrapper.class))).thenAnswer(inv ->
                query(inv.getArgument(0)).stream().findFirst().orElse(null));
        when(svc.update(any(Wrapper.class))).thenAnswer(inv -> {
            updateCalls++;
            LambdaUpdateWrapper<DispatchCommentRecord> w = inv.getArgument(0);
            Matcher set = Pattern.compile("status=#\\{[^}]*?(MPGENVAL\\d+)\\}").matcher(w.getSqlSet());
            if (!set.find()) throw new IllegalStateException("只支持 SET status: " + w.getSqlSet());
            CommentRecordStatusEnum target = (CommentRecordStatusEnum) w.getParamNameValuePairs().get(set.group(1));
            List<DispatchCommentRecord> hit = query(w);
            hit.forEach(r -> r.setStatus(target));
            return !hit.isEmpty();
        });
    }

    DispatchCommentRecord add(Long projectId, Long eventId, Long jobTaskId, Long deviceId,
                              CommentRecordStatusEnum status, LocalDateTime trigger) {
        DispatchCommentRecord r = new DispatchCommentRecord();
        r.setId(seq++);
        r.setProjectId(projectId);
        r.setEventId(eventId);
        r.setJobTaskId(jobTaskId);
        r.setDeviceId(deviceId);
        r.setStatus(status);
        r.setTriggerTime(trigger);
        rows.add(r);
        return r;
    }

    static void inject(Object target, String field, Object value) {
        try {
            Field f = target.getClass().getDeclaredField(field);
            f.setAccessible(true);
            f.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final Pattern PARAM = Pattern.compile("MPGENVAL\\d+");
    private static final Pattern COND = Pattern.compile(
            "(\\w+) (=|IN|IS NULL)(?: #\\{[^}]*?(MPGENVAL\\d+)\\}| \\(([^)]*)\\))?");

    @SuppressWarnings({"unchecked", "rawtypes"})
    private List<DispatchCommentRecord> query(Wrapper<?> w) {
        AbstractWrapper aw = (AbstractWrapper) w;
        String seg = aw.getSqlSegment();
        Map<String, Object> params = aw.getParamNameValuePairs();
        String orderBy = null;
        int ob = seg.indexOf("ORDER BY");
        if (ob >= 0) {
            orderBy = seg.substring(ob + "ORDER BY".length()).trim();
            seg = seg.substring(0, ob);
        }
        boolean limit1 = false;
        if (orderBy != null && orderBy.endsWith("LIMIT 1")) {
            limit1 = true;
            orderBy = orderBy.substring(0, orderBy.length() - "LIMIT 1".length()).trim();
        } else if (seg.trim().endsWith("LIMIT 1")) {
            limit1 = true;
            seg = seg.substring(0, seg.lastIndexOf("LIMIT 1"));
        }
        List<DispatchCommentRecord> out = new ArrayList<>(rows);
        Matcher m = COND.matcher(seg);
        while (m.find()) {
            Function<DispatchCommentRecord, Object> getter = COLS.get(m.group(1));
            if (getter == null) throw new IllegalStateException("不支持列 " + m.group(1) + " 于 " + seg);
            switch (m.group(2)) {
                case "=" -> {
                    String expect = String.valueOf(params.get(m.group(3)));
                    out = out.stream().filter(d -> expect.equals(String.valueOf(getter.apply(d)))).collect(Collectors.toList());
                }
                case "IS NULL" -> out = out.stream().filter(d -> getter.apply(d) == null).collect(Collectors.toList());
                case "IN" -> {
                    var in = PARAM.matcher(m.group(4)).results()
                            .map(r -> String.valueOf(params.get(r.group()))).collect(Collectors.toSet());
                    out = out.stream().filter(d -> in.contains(String.valueOf(getter.apply(d)))).collect(Collectors.toList());
                }
                default -> throw new IllegalStateException(m.group(2));
            }
        }
        if (orderBy != null && !orderBy.isEmpty()) {
            String[] parts = orderBy.split(" ");
            Function<DispatchCommentRecord, Object> getter = COLS.get(parts[0]);
            Comparator<DispatchCommentRecord> cmp = Comparator.comparing(d -> (Comparable) getter.apply(d));
            if (orderBy.endsWith("DESC")) cmp = cmp.reversed();
            out.sort(cmp);
        }
        if (limit1 && out.size() > 1) out = new ArrayList<>(out.subList(0, 1));
        return out;
    }
}
