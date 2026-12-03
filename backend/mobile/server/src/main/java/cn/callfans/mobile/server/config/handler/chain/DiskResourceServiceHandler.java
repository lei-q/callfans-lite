package cn.callfans.mobile.server.config.handler.chain;

import cn.callfans.mobile.server.impl.forest.client.NodeClient;
import cn.callfans.mobile.server.impl.forest.cmdexec.remote.ExecRemote;
import cn.callfans.mobile.server.config.handler.chain.enums.DiskHandlerMarkEnum;
import cn.callfans.mobile.server.config.handler.chain.param.DiskChainParam;
import cn.callfans.mobile.api.config.handler.AbstractChainServiceHandler;
import cn.callfans.mobile.api.config.handler.base.HandlerBO;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import com.jcraft.jsch.JSchException;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * @描述：外部磁盘可用空间检查
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月14日 16:53
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public class DiskResourceServiceHandler implements AbstractChainServiceHandler<DiskChainParam> {


    @Override
    public HandlerBO<DiskChainParam> handler(HandlerBO<DiskChainParam> param) {
        if (param.getData() == null) {
            throw new BusinessException(I18nUtils.getMessage("error.disk.data.empty"));
        }
        DiskChainParam data = param.getData();
        ExecRemote execRemote = new ExecRemote(data.getDiskIp(), data.getDiskUserName(), data.getDiskPawd(), true);
        try {
            String partitionsSize = NodeClient.getPartitionsUse(execRemote);
            if ("100%".equals(partitionsSize)) {
                param.setIsSuccess(Boolean.FALSE);
                param.setErrorMsg(I18nUtils.getMessage("error.disk.space.insufficient"));
            }
        } catch (JSchException | IOException e) {
            param.setIsSuccess(Boolean.FALSE);
            if (e.getMessage().contains("password")) {
                param.setErrorMsg(I18nUtils.getMessage("error.disk.credentials.error"));
            } else {
                param.setErrorMsg(I18nUtils.getMessage("error.disk.usage.check.failed", e.getMessage()));
            }

        }
        return param;
    }

    @Override
    public String mark() {
        return DiskHandlerMarkEnum.DISK_HANDLER.name();
    }

    @Override
    public int getOrder() {
        return 2;
    }
}
