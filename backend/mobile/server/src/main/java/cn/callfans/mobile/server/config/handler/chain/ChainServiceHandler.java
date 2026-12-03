package cn.callfans.mobile.server.config.handler.chain;

import cn.callfans.commons.utils.collection.CollectionUtils;
import cn.callfans.mobile.api.config.handler.AbstractChainServiceHandler;
import cn.callfans.mobile.api.config.handler.base.HandlerBO;
import cn.callfans.commons.exception.BusinessException;
import org.springframework.beans.BeansException;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * @描述：外部磁盘责任链
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月22日 14:20
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public final class ChainServiceHandler<T> implements ApplicationContextAware, CommandLineRunner {

    /**
     * 应用上下文-通过Spring-IOC获取BEAN实例
     */
    private ApplicationContext applicationContext;
    /**
     * 责任链实现类
     * <p>
     * Key：{@link AbstractChainServiceHandler#mark()}
     * Val：{@link AbstractChainServiceHandler} 一组责任链实现 Spring Bean 集合
     * <p>
     * 比如有一个商品上架模板创建责任链，实例如下：
     * Key：MERCHANT_ADMIN_CREATE_PRODUCT_TEMPLATE_KEY
     * Val：
     */
    private final Map<String, List<AbstractChainServiceHandler<T>>> abstractChainHandlerContainer = new HashMap<>();

    public HandlerBO<T> handler(String mark, HandlerBO<T> data) {
        List<AbstractChainServiceHandler<T>> abstractChainServiceHandlers = abstractChainHandlerContainer.get(mark);
        if (CollectionUtils.isAnyEmpty(abstractChainServiceHandlers)) {
            throw new BusinessException(String.format("[%s] Chain of Responsibility ID is undefined.", mark));
        }
        for (AbstractChainServiceHandler<T> abstractChainServiceHandler : abstractChainServiceHandlers) {
            if (data.getIsSuccess()) {
                data = abstractChainServiceHandler.handler(data);
            } else {
                break;
            }
        }
//        abstractChainServiceHandlers.forEach(chain -> chain.handler(data));
        return data;
    }

    @Override
    public void run(String... args) throws Exception {
        // 从 Spring IOC 容器中获取指定接口 Spring Bean 集合
        Map<String, AbstractChainServiceHandler> chainFilterMap = applicationContext.getBeansOfType(AbstractChainServiceHandler.class);
        // 遍历所有获取到的Bean，并将它们根据mark分类存入抽象责任链容器中
        chainFilterMap.forEach((beanName, bean) -> {
            // 判断 Mark 是否已经存在抽象责任链容器中，如果已经存在直接向集合新增；如果不存在，创建 Mark 和对应的集合
            List<AbstractChainServiceHandler<T>> abstractChainHandlers = abstractChainHandlerContainer.getOrDefault(bean.mark()
                    , new ArrayList<>());
            abstractChainHandlers.add(bean);
            abstractChainHandlerContainer.put(bean.mark(), abstractChainHandlers);
        });
        // 遍历抽象责任链容器，对每个 Mark 对应的责任链实现类集合进行排序
        abstractChainHandlerContainer.forEach((mark, chainHandlers) -> {
            // 对每个 Mark 对应的责任链实现类集合进行排序，优先级小的在前
            chainHandlers.sort(Comparator.comparing(Ordered::getOrder));
        });
    }

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        this.applicationContext = applicationContext;
    }
}
