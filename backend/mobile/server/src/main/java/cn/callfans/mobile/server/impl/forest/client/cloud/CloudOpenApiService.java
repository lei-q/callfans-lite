package cn.callfans.mobile.server.impl.forest.client.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudScrollPage;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudScroller;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 云 IaaS 开放平台接口服务。
 * <p>
 * 平台所有接口都返回 {@code {code, message, data, traceId}} 统一封装，业务失败时
 * {@code data} 为 {@code null}，这里统一拆包并转换成 {@link BusinessException}；
 * 滚动查询接口统一按游标翻页，直到拉完为止。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudOpenApiService {

    /**
     * 滚动查询单批条数，平台允许 1～2000
     */
    @Value("${callfans.cloud.page-size:200}")
    private int pageSize;

    /**
     * 单次滚动查询的最大轮数，防止游标未推进时无限循环
     */
    private static final int MAX_SCROLL_ROUNDS = 1000;

    @Resource
    private CloudOpenApiClient client;

    /**
     * 获取平台接口客户端，需要直接使用原始封装时使用。
     *
     * @return 平台接口客户端
     */
    public CloudOpenApiClient client() {
        return client;
    }

    /**
     * 拆开平台统一响应封装，取出业务数据。
     *
     * @param response 平台响应
     * @param <T>      业务数据类型
     * @return 业务数据
     * @throws BusinessException 响应为空或业务失败时抛出
     */
    public <T> T unwrap(CloudApiResponse<T> response) {
        if (response == null) {
            throw new BusinessException("云平台接口未返回内容");
        }
        if (response.getData() == null) {
            throw new BusinessException("云平台接口调用失败，code=" + response.getCode()
                    + "，message=" + response.getMessage() + "，traceId=" + response.getTraceId());
        }
        return response.getData();
    }

    /**
     * 按游标滚动查询，直到拉完所有分页。
     * <p>
     * 平台滚动查询是键集分页：不支持 OFFSET、也不返回总数，下一批要用响应里的
     * {@code nextCursor} 原样回传，筛选条件必须保持不变。
     *
     * @param pageFetcher 分页拉取函数，接收本次滚动窗口，返回平台响应
     * @param <I>         结果项类型
     * @param <R>         分页结果类型
     * @return 全部结果项
     */
    public <I, R extends CloudScrollPage<I>> List<I> scrollAll(Function<CloudScroller, CloudApiResponse<R>> pageFetcher) {
        List<I> all = new ArrayList<>();
        CloudScroller scroller = CloudScroller.builder().size(pageSize).build();
        int rounds = 0;
        while (true) {
            if (++rounds > MAX_SCROLL_ROUNDS) {
                throw new BusinessException("云平台滚动查询超过最大轮数 " + MAX_SCROLL_ROUNDS + "，疑似游标未推进");
            }
            R page = unwrap(pageFetcher.apply(scroller));
            if (page == null || page.getItems() == null || page.getItems().isEmpty()) {
                break;
            }
            all.addAll(page.getItems());
            if (!Boolean.TRUE.equals(page.getHasMore())) {
                break;
            }
            Map<String, Object> cursor = page.getNextCursor();
            if (cursor == null || cursor.isEmpty()) {
                break;
            }
            scroller = CloudScroller.builder().cursor(cursor).size(pageSize).build();
        }
        return all;
    }
}
