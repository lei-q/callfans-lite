package cn.callfans.social.api.config.server.job;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.service.dispatch.DispatchCoreService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings({"unchecked", "rawtypes"})
class ProjectAutoStartJobTest {

    private ProjectAutoStartJob job;
    private DispatchCoreService core;
    private IService<DispatchProject> svc;
    private final List<DispatchProject> db = new ArrayList<>();
    private LocalDateTime now;

    @BeforeEach
    void setUp() throws Exception {
        job = new ProjectAutoStartJob();
        core = mock(DispatchCoreService.class);
        svc = mock(IService.class);
        DispatchProjectRepository repo = mock(DispatchProjectRepository.class);
        when(repo.getService()).thenReturn(svc);
        // 假库：返回 db 里全部（真实 SQL 过滤由查询条件保证；Job 内另有防御性二次过滤）
        when(svc.list(any(Wrapper.class))).thenAnswer(inv -> new ArrayList<>(db));
        set("dispatchProjectRepository", repo);
        set("dispatchCoreService", core);
        now = LocalDateTime.now();
    }

    private void set(String name, Object v) throws Exception {
        Field f = ProjectAutoStartJob.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(job, v);
    }

    private DispatchProject p(long id, Boolean auto, ProjectStatusEnum st, LocalDateTime start) {
        DispatchProject p = new DispatchProject();
        p.setId(id);
        p.setAutoStart(auto);
        p.setProjectStatus(st);
        p.setStartTime(start);
        db.add(p);
        return p;
    }

    @Test
    @DisplayName("只启动 autoStart=true 且 CONFIGURING 且 startTime<=now 的项目；autoStart=false / 未到点 / 无 startTime / 非 CONFIGURING 一律不碰")
    void onlyDueAutoStartProjects() {
        p(1, true, ProjectStatusEnum.CONFIGURING, now.minusMinutes(1));
        p(2, false, ProjectStatusEnum.CONFIGURING, now.minusMinutes(1));
        p(3, true, ProjectStatusEnum.CONFIGURING, now.plusMinutes(5));
        p(4, true, ProjectStatusEnum.CONFIGURING, null);
        p(5, true, ProjectStatusEnum.EXECUTING, now.minusMinutes(1));
        p(6, null, ProjectStatusEnum.CONFIGURING, now.minusMinutes(1));

        job.scan(now);

        verify(core).start("1");
        verify(core, times(1)).start(anyString());
    }

    @Test
    @DisplayName("启动失败只记日志；同一项目最多尝试 3 次，之后不再重试；其它项目不受影响")
    void failureRetriesCapped() {
        p(1, true, ProjectStatusEnum.CONFIGURING, now.minusMinutes(1));
        p(2, true, ProjectStatusEnum.CONFIGURING, now.minusMinutes(1));
        doThrow(new BusinessException("boom")).when(core).start("1");

        for (int i = 0; i < 6; i++) {
            job.scan(now);
        }
        verify(core, times(3)).start("1");
        verify(core, times(6)).start("2");
    }

    @Test
    @DisplayName("没有待启动项目：不调用 start")
    void nothingToStart() {
        job.scan(now);
        verify(core, never()).start(anyString());
    }
}
