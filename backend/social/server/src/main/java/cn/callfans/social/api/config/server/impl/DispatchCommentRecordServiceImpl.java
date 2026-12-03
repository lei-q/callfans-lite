package cn.callfans.social.api.config.server.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchCommentRecord;
import cn.callfans.social.api.config.server.mapper.DispatchCommentRecordMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchCommentRecordServiceImpl extends ServiceImpl<DispatchCommentRecordMapper, DispatchCommentRecord> {
}