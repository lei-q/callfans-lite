package cn.callfans.mobile.server.impl.device;


import cn.callfans.mobile.api.service.device.IAndroidConfigImeiService;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.callfans.mobile.api.entities.AndroidConfigImei;
import cn.callfans.mobile.server.impl.device.mapper.AndroidConfigImeiMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

/**
 * <p>
 * imei
 * </p>
 *
 * @author everyBody
 * @since 2023-12-23
 */
@Slf4j
@Service
@DS(DB.CS)
@Transactional(rollbackFor = Exception.class)
public class AndroidConfigImeiServiceImpl extends ServiceImpl<AndroidConfigImeiMapper, AndroidConfigImei> implements IAndroidConfigImeiService {

}
