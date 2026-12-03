package cn.callfans.mobile.server.config.handler.chain;

import cn.callfans.mobile.server.config.handler.chain.enums.DiskHandlerMarkEnum;
import cn.callfans.mobile.server.config.handler.chain.param.DiskChainParam;
import cn.callfans.mobile.api.config.handler.AbstractChainServiceHandler;
import cn.callfans.mobile.api.config.handler.base.HandlerBO;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import cn.hutool.core.net.NetUtil;
import cn.hutool.core.util.StrUtil;
import org.springframework.stereotype.Component;

/**
 * @描述：检查外部磁盘链接
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月14日 16:59
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public class DiskConnHandler implements AbstractChainServiceHandler<DiskChainParam> {

    @Override
    public HandlerBO<DiskChainParam> handler(HandlerBO<DiskChainParam> param) throws BusinessException {
        if (param.getData() == null) {
            throw new BusinessException(I18nUtils.getMessage("error.disk.data.empty"));
        }
        param.setIsSuccess(Boolean.TRUE);
        DiskChainParam data = param.getData();
        if (!NetUtil.ping(data.getDiskIp(), 1000)) {
            param.setIsSuccess(Boolean.FALSE);
            param.setErrorMsg(I18nUtils.getMessage("error.disk.ip.invalid", data.getDiskIp()));
        }
        return param;
    }

    @Override
    public int getOrder() {
        return 1;
    }

    @Override
    public String mark() {
        return DiskHandlerMarkEnum.DISK_HANDLER.name();
    }
}
