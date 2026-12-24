package cn.callfans.social.api.config.server.impl.account;

import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 轮询兜底的「进行中」判定。
 * <p>
 * 旧实现只认 Running，Waiting 直接掉进失败分支；轮询重试耗尽时还会把仍在执行的作业判成失败。
 */
class AccountLoginPollingFallbackTest {

    @Test
    @DisplayName("Waiting / Running 都算进行中，不能判失败")
    void inProgressStates() {
        assertTrue(AccountAdminServiceImpl.isLoginJobInProgress(RunProcessVo.State.WAITING));
        assertTrue(AccountAdminServiceImpl.isLoginJobInProgress(RunProcessVo.State.RUNNING));
    }

    @Test
    @DisplayName("终态与未知状态不算进行中")
    void terminalStates() {
        assertFalse(AccountAdminServiceImpl.isLoginJobInProgress(RunProcessVo.State.SUCCESSFUL));
        assertFalse(AccountAdminServiceImpl.isLoginJobInProgress(RunProcessVo.State.FAILED));
        assertFalse(AccountAdminServiceImpl.isLoginJobInProgress(RunProcessVo.State.CANCELED));
        assertFalse(AccountAdminServiceImpl.isLoginJobInProgress(RunProcessVo.State.TIMEOUT));
        assertFalse(AccountAdminServiceImpl.isLoginJobInProgress(null));
        assertFalse(AccountAdminServiceImpl.isLoginJobInProgress(""));
    }
}
