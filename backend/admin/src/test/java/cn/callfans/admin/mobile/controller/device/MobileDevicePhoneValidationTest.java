package cn.callfans.admin.mobile.controller.device;

import cn.callfans.admin.mobile.controller.device.req.OnClickNewDeviceReq;
import cn.callfans.admin.mobile.controller.device.req.UpdateMobileDeviceReq;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.dto.OnClickNewDeviceDTO;
import cn.callfans.mobile.api.service.device.param.UpdateMobileDeviceParam;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class MobileDevicePhoneValidationTest {
    private final MobileDeviceController controller = new MobileDeviceController();
    private final IMobileDeviceService deviceService = mock(IMobileDeviceService.class);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "mobileDeviceService", deviceService);
    }

    @Test
    void rejectsInvalidPhoneBeforeCreatingOrUpdatingDevice() {
        OnClickNewDeviceReq create = new OnClickNewDeviceReq();
        create.setPhoneNumber("0");
        assertThrows(BusinessException.class, () -> controller.onClickNewDevice(create));
        assertThrows(BusinessException.class, () -> controller.update(updateWith("123abc"), null));
        verifyNoInteractions(deviceService);
    }

    @Test
    void acceptsFormattedInternationalPhoneAndOptionalBlankPhone() throws Exception {
        OnClickNewDeviceReq create = new OnClickNewDeviceReq();
        create.setPhoneNumber("+1 (202) 555-0134");

        controller.onClickNewDevice(create);
        controller.update(updateWith(""), null);

        verify(deviceService).aiBoxOneClickNewDevice(any(OnClickNewDeviceDTO.class));
        verify(deviceService).updateMobileDeviceByIds(any(UpdateMobileDeviceParam.class));
    }

    private UpdateMobileDeviceReq updateWith(String phoneNumber) {
        UpdateMobileDeviceReq.ModifyDeviceInfoReq info = new UpdateMobileDeviceReq.ModifyDeviceInfoReq();
        info.setPhoneNumber(phoneNumber);
        UpdateMobileDeviceReq update = new UpdateMobileDeviceReq();
        update.setOperation("MODIFY");
        update.setModifyDeviceInfoReq(info);
        return update;
    }
}
