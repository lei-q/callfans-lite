package cn.callfans.mobile.server.impl.app;


import cn.callfans.mobile.api.service.app.IAppInstallRecordService;
import cn.callfans.mobile.api.service.app.param.PageInstallRecordParam;
import com.alibaba.fastjson.JSON;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.callfans.mobile.api.entities.InstallRecord;
import cn.callfans.mobile.api.service.app.dto.PageInstallRecordDTO;
import cn.callfans.mobile.server.impl.app.mapper.AppInstallRecordMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;


/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-06
 */
@Slf4j
@Service
@DS(DB.CS)
@Transactional(rollbackFor = Exception.class)
public class AppInstallRecordServiceImpl extends ServiceImpl<AppInstallRecordMapper, InstallRecord> implements IAppInstallRecordService {


    @Resource
    private AppInstallRecordMapper recordMapper;

    @Override
    public Page<PageInstallRecordDTO> selectPage(IPage<PageInstallRecordDTO> page, PageInstallRecordParam req) {
        Page<PageInstallRecordDTO> pageInstallRecordDTOPage = recordMapper.selectInstallRecordPage(page, req);
        log.info("持久层查询结果：【{}】", JSON.toJSONString(pageInstallRecordDTOPage));
        return pageInstallRecordDTOPage;
    }
}
