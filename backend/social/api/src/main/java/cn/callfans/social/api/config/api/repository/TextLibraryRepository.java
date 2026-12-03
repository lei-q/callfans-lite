package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.enums.TextLibState;
import cn.callfans.social.api.config.api.dto.text.TextLibBatchDTO;
import cn.callfans.social.api.config.api.dto.text.TextLibPageDTO;
import cn.callfans.social.api.config.api.dto.text.TextLibUpdDTO;
import cn.callfans.social.api.config.api.vo.text.TextLibDetailVo;
import cn.callfans.social.api.config.api.vo.text.TextPageVo;
import cn.callfans.social.api.config.api.entities.TextLibrary;
import com.baomidou.mybatisplus.core.metadata.IPage;

import java.util.List;

/**
 * @描述：文本库仓储服务
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月08日 9:42
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public interface TextLibraryRepository extends BaseRepository<TextLibrary> {

    /**
     * 批量取消
     * @param ids
     * @return
     */
    Boolean cancelTextLibraryByIds(List<String> ids);

    /**
     * 批量开始执行
     * @param ids
     * @return
     */
    Boolean startTextLibraryByIds(List<String> ids);

    /**
     * 启用或禁用文本库
     * @param textLibState
     * @param textIds
     * @return
     */
    Boolean modifyTextLibraryState(TextLibState textLibState, List<String> textIds);

    /**
     * 新增或修改文本库信息
     * @param textLibrary
     * @return
     */
    String addOrUpdateTextLibrary(TextLibUpdDTO textLibrary);

    /**
     * 批量删除文本库
     * @param ids
     * @return
     */
    Boolean deleteTextLibraryByIds(List<String> ids);

    /**
     * 文本库分页查询
     * @param page
     * @return
     */
    IPage<TextPageVo> pageTextLibrary(TextLibPageDTO page);

    /**
     * 获取文本库详情
     * @param id
     * @return
     */
    TextLibDetailVo detailTextLibraryById(String id);

    List<TextLibDetailVo> detailListById(String id);

    /**
     * 批量更新文本库资源链接
     * @param dto
     */
    void batchUpdateTextLibrary(TextLibBatchDTO dto);

    /**
     * 批量更新并判断是否忽略禁用值
     * @param upDbs
     * @return
     * @throws IllegalAccessException
     */
    boolean updateBatchWithState(TextLibrary upDbs) throws IllegalAccessException;

    TextLibrary clearComfyuiHistory(String textId, String source);

    TextLibrary lock(String textId);

    TextLibrary unlock(String textId);
}
