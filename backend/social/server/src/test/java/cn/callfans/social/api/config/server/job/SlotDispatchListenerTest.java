package cn.callfans.social.api.config.server.job;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.task.SystemTaskMessageDTO;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.event.AiboxSlotReleasedEvent;
import cn.callfans.social.api.config.server.job.SlotAdmissionService.AdmissionResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SlotDispatchListener} 单元测试。
 * <p>
 * 核心回归点：板卡队列唤醒时，同一个设备上已有任务在执行（L1 占位被占 / DB 里还有
 * IN_EXECUTION 日志），排队中的第二条任务<b>不能</b>被直接 execute，只能挪到队尾等待，
 * 否则会出现"同一设备两个任务同时执行中"。
 */
class SlotDispatchListenerTest {

    private static final String NODE_IP = "10.0.0.1";
    private static final String DEVICE_ID = "1001";
    private static final String DEVICE_IP = "10.0.0.11";

    private SlotDispatchListener listener;
    private BoardQueueService boardQueueService;
    private SlotAdmissionService slotAdmissionService;
    private TaskExecutorService taskExecutorService;
    private IMobileDeviceService mobileDeviceService;
    private QueueDiagnosisService queueDiagnosisService;

    private SystemTaskMessageDTO msg;

    @BeforeEach
    void setUp() throws Exception {
        listener = new SlotDispatchListener();
        boardQueueService = mock(BoardQueueService.class);
        slotAdmissionService = mock(SlotAdmissionService.class);
        taskExecutorService = mock(TaskExecutorService.class);
        mobileDeviceService = mock(IMobileDeviceService.class);
        queueDiagnosisService = mock(QueueDiagnosisService.class);
        inject("boardQueueService", boardQueueService);
        inject("slotAdmissionService", slotAdmissionService);
        inject("taskExecutorService", taskExecutorService);
        inject("mobileDeviceService", mobileDeviceService);
        inject("queueDiagnosisService", queueDiagnosisService);

        MobileDevice device = new MobileDevice();
        device.setId(Long.valueOf(DEVICE_ID));
        device.setDeviceIp(DEVICE_IP);
        device.setNodeIp(NODE_IP);
        when(mobileDeviceService.getById(DEVICE_ID)).thenReturn(device);

        msg = newMessage();

        // 队首一条消息，取完即空
        when(boardQueueService.poll(NODE_IP)).thenReturn(msg, (SystemTaskMessageDTO) null);
    }

    @Test
    @DisplayName("设备仍有 L1 占位: 不执行, 移到队尾")
    void deviceBusyByL1_requeuesToTail() {
        when(taskExecutorService.tryOccupy(DEVICE_IP)).thenReturn(false);

        listener.onSlotReleased(event());

        verify(taskExecutorService, never()).execute(any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean());
        verify(boardQueueService, times(1)).requeueTail(eq(NODE_IP), eq(msg));
        // 没有占到位就不该去准入、更不该白白释放别人的占位
        verify(slotAdmissionService, never()).admit(any());
        verify(taskExecutorService, never()).releaseOccupy(anyString());
    }

    @Test
    @DisplayName("L1 空闲但 DB 还有 IN_EXECUTION: 释放占位并移到队尾")
    void deviceBusyByDb_requeuesToTail() {
        when(taskExecutorService.tryOccupy(DEVICE_IP)).thenReturn(true);
        when(taskExecutorService.isDeviceBusyInDb(eq(DEVICE_ID), anyString())).thenReturn(true);

        listener.onSlotReleased(event());

        verify(taskExecutorService, never()).execute(any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean());
        verify(taskExecutorService, times(1)).releaseOccupy(DEVICE_IP);
        verify(boardQueueService, times(1)).requeueTail(eq(NODE_IP), eq(msg));
        verify(slotAdmissionService, never()).admit(any());
    }

    @Test
    @DisplayName("设备空闲: 正常执行并清理排队元信息")
    void deviceFree_executesAndClearsMeta() {
        when(taskExecutorService.tryOccupy(DEVICE_IP)).thenReturn(true);
        when(taskExecutorService.isDeviceBusyInDb(eq(DEVICE_ID), anyString())).thenReturn(false);
        when(slotAdmissionService.admit(any())).thenReturn(AdmissionResult.runNow());
        // execute 成功后任务进入 IN_EXECUTION
        doAnswer(inv -> {
            msg.getSystemTask().setTaskStatus(TaskStatusEnum.IN_EXECUTION);
            return null;
        }).when(taskExecutorService).execute(any(), any(), any(), eq(true));

        listener.onSlotReleased(event());

        verify(taskExecutorService, times(1)).execute(any(), any(), any(), eq(true));
        verify(boardQueueService, times(1)).clearMeta(123L);
        verify(taskExecutorService, never()).releaseOccupy(anyString());
        verify(boardQueueService, never()).requeueTail(anyString(), any());
    }

    @Test
    @DisplayName("板卡槽位已满: 释放占位并放回队首")
    void slotFull_releasesOccupyAndRequeuesHead() {
        when(taskExecutorService.tryOccupy(DEVICE_IP)).thenReturn(true);
        when(taskExecutorService.isDeviceBusyInDb(eq(DEVICE_ID), anyString())).thenReturn(false);
        when(slotAdmissionService.admit(any()))
                .thenReturn(AdmissionResult.queue(cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum.BOARD_SLOT_FULL));

        listener.onSlotReleased(event());

        verify(taskExecutorService, never()).execute(any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean());
        verify(taskExecutorService, times(1)).releaseOccupy(DEVICE_IP);
        verify(boardQueueService, times(1)).requeueHead(eq(NODE_IP), eq(msg));
        // 仍拿不到槽位要把原因写进排队诊断，否则前端只能看到"队列中"
        verify(queueDiagnosisService, times(1)).diagnoseQueued(eq(NODE_IP), eq(msg), any(), any());
    }

    @Test
    @DisplayName("execute 抛异常: 释放占位与槽位并移到队尾")
    void executeThrows_releasesAndRequeuesTail() {
        when(taskExecutorService.tryOccupy(DEVICE_IP)).thenReturn(true);
        when(taskExecutorService.isDeviceBusyInDb(eq(DEVICE_ID), anyString())).thenReturn(false);
        when(slotAdmissionService.admit(any())).thenReturn(AdmissionResult.runNow());
        org.mockito.Mockito.doThrow(new RuntimeException("boom"))
                .when(taskExecutorService).execute(any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean());

        listener.onSlotReleased(event());

        verify(taskExecutorService, times(1)).releaseOccupy(DEVICE_IP);
        verify(boardQueueService, times(1)).clearInflight(NODE_IP, DEVICE_IP);
        verify(boardQueueService, times(1)).requeueTail(eq(NODE_IP), eq(msg));
        verify(boardQueueService, never()).requeueHead(anyString(), any());
    }

    private AiboxSlotReleasedEvent event() {
        return new AiboxSlotReleasedEvent(this, NODE_IP, null, "TEST");
    }

    private static SystemTaskMessageDTO newMessage() {
        SystemTask systemTask = new SystemTask();
        systemTask.setId("9001");
        systemTask.setTaskStatus(TaskStatusEnum.IN_QUEUE);

        SystemTaskLog log = new SystemTaskLog();
        log.setId("123");
        log.setTaskStatus(TaskStatusEnum.IN_QUEUE);

        SystemTaskMessageDTO dto = new SystemTaskMessageDTO();
        dto.setDeviceId(DEVICE_ID);
        dto.setSystemTask(systemTask);
        dto.setSystemTaskLog(log);
        return dto;
    }

    private void inject(String fieldName, Object value) throws Exception {
        Field field = SlotDispatchListener.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(listener, value);
    }
}