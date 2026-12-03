package cn.callfans.mobile.server.impl.app.mapper;

import cn.callfans.mobile.api.entities.ApkUploadRecord;
import cn.callfans.mobile.api.service.app.dto.SelectAPKDTO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-08
 */
@Mapper
public interface ApkUploadRecordMapper extends BaseMapper<ApkUploadRecord> {


    List<SelectAPKDTO> selectUnionApkInfo(@Param("appId") String appId, @Param("packageName") String packageName,
                                          @Param("apkVersion") String apkVersion, @Param("apkName") String apkName);
}
