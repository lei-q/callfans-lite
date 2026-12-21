package cn.callfans.admin.social.controller.admin.upload;

import com.gy.oss.OssUtil;
import com.gy.oss.config.OssConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UploadFilePreviewTest {
    private final UploadFile controller = new UploadFile();
    private final OssUtil oss = mock(OssUtil.class);
    private final VideoCoverService coverService = mock(VideoCoverService.class);
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @BeforeEach
    void setUp() {
        OssConfig config = new OssConfig();
        config.setBucketName("materials");
        ReflectionTestUtils.setField(controller, "ossConfig", config);
        ReflectionTestUtils.setField(controller, "ossUtil", oss);
        ReflectionTestUtils.setField(controller, "videoCoverService", coverService);
    }

    @Test
    void missingReportHasNoFakeMediaBody() throws Exception {
        when(oss.statObject(anyString(), anyString())).thenReturn(null);

        controller.view("report.md", request, response);

        assertEquals(404, response.getStatus());
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertEquals(0, response.getContentAsByteArray().length);
        verify(oss, never()).getObject(anyString(), anyString());
    }

    @Test
    void storageFailureReturnsBadGateway() throws Exception {
        when(oss.statObject(anyString(), anyString())).thenThrow(new RuntimeException("storage unavailable"));

        controller.view("image.jpg", request, response);

        assertEquals(502, response.getStatus());
        verify(oss, never()).getObject(anyString(), anyString());
    }

    @Test
    void videoRangeStreamsOnlyRequestedBytes() throws Exception {
        when(oss.statObject(anyString(), anyString())).thenReturn(new OssUtil.ObjectStat(10L, "etag"));
        byte[] contents = {2, 3, 4};
        when(oss.getObject("materials", "clip.MP4", 2, 3)).thenReturn(new ByteArrayInputStream(contents));
        request.addHeader("Range", "bytes=2-4");

        controller.view("clip.MP4", request, response);

        assertEquals(206, response.getStatus());
        assertEquals("video/mp4", response.getContentType().split(";")[0]);
        assertEquals("bytes 2-4/10", response.getHeader("Content-Range"));
        assertArrayEquals(contents, response.getContentAsByteArray());
    }

    @Test
    void rangePastEndReturns416WithoutOpeningTheObject() throws Exception {
        when(oss.statObject(anyString(), anyString())).thenReturn(new OssUtil.ObjectStat(10L, "etag"));
        request.addHeader("Range", "bytes=10-");

        controller.view("clip.mp4", request, response);

        assertEquals(416, response.getStatus());
        assertEquals("bytes */10", response.getHeader("Content-Range"));
        verify(oss, never()).getObject(anyString(), anyString());
        verify(oss, never()).getObject(anyString(), anyString(), anyLong(), anyLong());
    }

    @Test
    void legacyVideoCoverReturnsJpegWithoutChangingOriginalVideo() throws Exception {
        when(oss.statObject(anyString(), anyString())).thenReturn(new OssUtil.ObjectStat(10L, "etag-avi"));
        byte[] cover = {(byte) 0xff, (byte) 0xd8, (byte) 0xff};
        when(coverService.getCover("materials", "clip.AVI", "etag-avi", "avi")).thenReturn(cover);
        request.setParameter("preview", "cover");

        controller.view("clip.AVI", request, response);

        assertEquals(200, response.getStatus());
        assertEquals("image/jpeg", response.getContentType());
        assertArrayEquals(cover, response.getContentAsByteArray());
        verify(oss, never()).getObject(anyString(), anyString());
    }

    @Test
    void coverRequestDoesNotDecodeNonVideoObjects() throws Exception {
        when(oss.statObject(anyString(), anyString())).thenReturn(new OssUtil.ObjectStat(10L, "etag"));
        request.setParameter("preview", "cover");

        controller.view("image.jpg", request, response);

        assertEquals(415, response.getStatus());
        verifyNoInteractions(coverService);
        verify(oss, never()).getObject(anyString(), anyString());
    }
}
