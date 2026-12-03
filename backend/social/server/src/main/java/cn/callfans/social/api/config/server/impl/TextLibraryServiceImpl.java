package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.TextLibrary;
import cn.callfans.social.api.config.server.mapper.TextLibraryMapper;
import cn.callfans.social.api.config.api.service.ITextLibraryService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 文本库 服务实现类
 * </p>
 *
 * @author Harman/Kardon
 * @since 2025-05-07
 */
@Service
@DS(DB.CS)

public class TextLibraryServiceImpl extends ServiceImpl<TextLibraryMapper, TextLibrary> implements ITextLibraryService {

}
