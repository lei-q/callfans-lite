package cn.callfans.mobile.server.impl.image.mapper;



import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import cn.callfans.mobile.api.entities.Images;
import cn.callfans.mobile.api.service.image.dto.PageSelectImageDTO;
import cn.callfans.mobile.api.service.image.param.SelectPageImageParam;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author zhuyakang
 * @since 2024-03-01
 */
@Mapper
public interface ImagesMapper extends BaseMapper<Images> {

    Page<PageSelectImageDTO> selectPage(@Param("page") IPage<PageSelectImageDTO> page, @Param("con") SelectPageImageParam param);
}
