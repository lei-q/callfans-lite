package cn.callfans.mobile.api.config.handler;

import cn.callfans.mobile.api.config.handler.base.HandlerBO;
import org.springframework.core.Ordered;

/**
 * @描述：责任链
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月14日 16:46
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public interface AbstractChainServiceHandler<T> extends Ordered {

    /**
     * 执行责任链逻辑
     * @param t 执行入参
     */
    HandlerBO<T> handler(HandlerBO<T> t);

    /**
     * 责任链组件标识
     * @return
     */
    String mark();

    @Override
    default int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
