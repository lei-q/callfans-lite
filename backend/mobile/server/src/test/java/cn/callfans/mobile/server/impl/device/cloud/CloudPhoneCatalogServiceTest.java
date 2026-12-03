package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.server.impl.device.cloud.vo.CloudImageVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudPhoneBrandVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudPhoneModelVO;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudImageQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudImageRef;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudImageScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneModelQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneModelScrollResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机基础数据（镜像 / 品牌机型）查询的单元测试。
 *
 * @author everyBody
 */
class CloudPhoneCatalogServiceTest {

    private CloudPhoneCatalogService service;

    private CloudOpenApiClient cloudClient;

    @BeforeEach
    void setUp() {
        service = new CloudPhoneCatalogService();
        cloudClient = mock(CloudOpenApiClient.class);

        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", cloudClient);
        ReflectionTestUtils.setField(cloudApiService, "pageSize", 200);

        ReflectionTestUtils.setField(service, "cloudClient", cloudClient);
        ReflectionTestUtils.setField(service, "cloudApiService", cloudApiService);
        ReflectionTestUtils.setField(service, "errorTranslator", new CloudPlatformErrorTranslator());
        ReflectionTestUtils.setField(service, "cacheMs", 300000L);
    }

    @Test
    @DisplayName("查询镜像：平台镜像转成 name:tag 的展示名")
    void listImagesMapsDisplayName() {
        when(cloudClient.queryImages(any())).thenReturn(ok(CloudImageScrollResult.builder()
                .items(List.of(CloudImageQueryItem.builder()
                        .name("gms").tag("gms.A14.20261028.4")
                        .androidVersion("14").androidVersionLabel("Android 14")
                        .imageType(0).releaseType(1).build()))
                .size(200).hasMore(false).build()));

        List<CloudImageVO> images = service.listImages();

        assertEquals(1, images.size());
        CloudImageVO image = images.get(0);
        assertEquals("gms", image.getName());
        assertEquals("gms.A14.20261028.4", image.getTag());
        assertEquals("gms:gms.A14.20261028.4", image.getDisplayName());
        assertEquals("Android 14", image.getAndroidVersionLabel());
    }

    @Test
    @DisplayName("查询镜像：缓存未过期时不再打平台")
    void listImagesCachesResult() {
        when(cloudClient.queryImages(any())).thenReturn(ok(CloudImageScrollResult.builder()
                .items(List.of(CloudImageQueryItem.builder().name("gms").tag("v1").build()))
                .size(200).hasMore(false).build()));

        service.listImages();
        service.listImages();

        verify(cloudClient, times(1)).queryImages(any());
    }

    @Test
    @DisplayName("查询品牌机型：按品牌聚合，品牌按展示名排序")
    void listBrandsGroupsByBrand() {
        when(cloudClient.queryPhoneModels(any())).thenReturn(ok(CloudPhoneModelScrollResult.builder()
                .items(List.of(
                        CloudPhoneModelQueryItem.builder().code("M6AAQQVQF00").name("Google Pixel 7")
                                .brand("10").brandLabel("Google").model("Pixel 7").build(),
                        CloudPhoneModelQueryItem.builder().code("M2").name("Galaxy S23")
                                .brand("9").brandLabel("Samsung").model("S23").build(),
                        CloudPhoneModelQueryItem.builder().code("M3").name("Pixel 8")
                                .brand("10").brandLabel("Google").model("Pixel 8").build()))
                .size(200).hasMore(false).build()));

        List<CloudPhoneBrandVO> brands = service.listBrands(null);

        assertEquals(2, brands.size());
        assertEquals("Google", brands.get(0).getBrandLabel());
        assertEquals("10", brands.get(0).getBrand());
        assertEquals(2, brands.get(0).getModels().size());
        assertEquals("Samsung", brands.get(1).getBrandLabel());
        CloudPhoneModelVO model = brands.get(0).getModels().get(0);
        assertEquals("M6AAQQVQF00", model.getCode());
        assertEquals("M6AAQQVQF00 · Google Pixel 7", model.getDisplayName());
    }

    @Test
    @DisplayName("查询品牌机型：按品牌字典值过滤")
    void listBrandsFiltersByBrand() {
        when(cloudClient.queryPhoneModels(any())).thenReturn(ok(CloudPhoneModelScrollResult.builder()
                .items(List.of(
                        CloudPhoneModelQueryItem.builder().code("M6AAQQVQF00").name("Google Pixel 7")
                                .brand("10").brandLabel("Google").build(),
                        CloudPhoneModelQueryItem.builder().code("M2").name("Galaxy S23")
                                .brand("9").brandLabel("Samsung").build()))
                .size(200).hasMore(false).build()));

        List<CloudPhoneBrandVO> brands = service.listBrands("9");

        assertEquals(1, brands.size());
        assertEquals("Samsung", brands.get(0).getBrandLabel());
        assertTrue(brands.get(0).getModels().stream()
                .allMatch(m -> "M2".equals(m.getCode())));
    }

    @Test
    @DisplayName("解析机型编号：传品牌机型编号直接命中")
    void resolveModelCodeByCode() {
        stubModels();
        assertEquals("M6AAQQVQF00", service.resolveModelCode("Google", "M6AAQQVQF00"));
    }

    @Test
    @DisplayName("解析机型编号：传品牌 + 机型名，按品牌展示名或字典值都能反查")
    void resolveModelCodeByBrandAndName() {
        stubModels();
        assertEquals("M6AAQQVQF00", service.resolveModelCode("Google", "Google Pixel 7"));
        assertEquals("M6AAQQVQF00", service.resolveModelCode("10", "Google Pixel 7"));
        assertEquals("M6AAQQVQF00", service.resolveModelCode(null, "Google Pixel 7"));
        assertEquals("M6AAQQVQF00", service.resolveModelCode("Google", "Pixel 7"));
    }

    @Test
    @DisplayName("解析机型编号：同品牌机型重名时要求改传编号")
    void resolveModelCodeRejectsAmbiguousName() {
        when(cloudClient.queryPhoneModels(any())).thenReturn(ok(CloudPhoneModelScrollResult.builder()
                .items(List.of(
                        CloudPhoneModelQueryItem.builder().code("M1").name("Google Pixel 9a")
                                .brand("10").brandLabel("Google").build(),
                        CloudPhoneModelQueryItem.builder().code("M2").name("Google Pixel 9a")
                                .brand("10").brandLabel("Google").build()))
                .size(200).hasMore(false).build()));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.resolveModelCode("Google", "Google Pixel 9a"));
        assertTrue(exception.getMessage().contains("多个品牌机型编号"));
    }

    @Test
    @DisplayName("解析机型编号：机型不存在时报错")
    void resolveModelCodeRejectsUnknownModel() {
        stubModels();
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.resolveModelCode("Google", "不存在的机型"));
        assertTrue(exception.getMessage().contains("机型不存在"));
    }

    @Test
    @DisplayName("解析镜像：「名称:标签」直接拆分")
    void resolveImageByNameAndTag() {
        stubImages();
        CloudImageRef image = service.resolveImage("gms:gms.A14.20261028.4");
        assertEquals("gms", image.getName());
        assertEquals("gms.A14.20261028.4", image.getTag());
    }

    @Test
    @DisplayName("解析镜像：只传标签时按标签反查名称")
    void resolveImageByTagOnly() {
        stubImages();
        CloudImageRef image = service.resolveImage("A14.20261024.2");
        assertEquals("gms", image.getName());
        assertEquals("A14.20261024.2", image.getTag());
    }

    @Test
    @DisplayName("解析镜像：镜像不存在时报错")
    void resolveImageRejectsUnknownImage() {
        stubImages();
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.resolveImage("不存在的镜像"));
        assertTrue(exception.getMessage().contains("镜像不存在"));
    }

    /**
     * 造一份品牌机型数据。
     */
    private void stubModels() {
        when(cloudClient.queryPhoneModels(any())).thenReturn(ok(CloudPhoneModelScrollResult.builder()
                .items(List.of(
                        CloudPhoneModelQueryItem.builder().code("M6AAQQVQF00").name("Google Pixel 7")
                                .brand("10").brandLabel("Google").model("Pixel 7").build()))
                .size(200).hasMore(false).build()));
    }

    /**
     * 造一份镜像数据。
     */
    private void stubImages() {
        when(cloudClient.queryImages(any())).thenReturn(ok(CloudImageScrollResult.builder()
                .items(List.of(
                        CloudImageQueryItem.builder().name("gms").tag("gms.A14.20261028.4").build(),
                        CloudImageQueryItem.builder().name("gms").tag("A14.20261024.2").build()))
                .size(200).hasMore(false).build()));
    }

    private <T> CloudApiResponse<T> ok(T data) {
        CloudApiResponse<T> response = new CloudApiResponse<>();
        response.setCode(200000000);
        response.setMessage("success");
        response.setData(data);
        response.setTraceId("test");
        return response;
    }
}
