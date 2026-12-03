package cn.callfans.mobile.server.impl.forest.client;

import cn.callfans.social.api.config.api.dto.forest.body.CloudBoardBody;
import com.dtflys.forest.annotation.*;
import org.springframework.stereotype.Component;

import java.util.List;

@Component("mobileRpaClient")
@BaseRequest(baseURL = "#{callfans.rpa.baseUrl}")
public interface MobileRpaClient {

    @Post(url = "/robots/board/",
            connectTimeout = 10000, readTimeout = 15000)
    void updateBoard(@JSONBody CloudBoardBody cloudBoardBody);

    @Post(url = "/robots/board/batch/",
            connectTimeout = 10000, readTimeout = 15000)
    void updateBoards(@JSONBody List<CloudBoardBody> boardList);

    @Delete(url = "/robots/board/${boardId}/",
            connectTimeout = 10000, readTimeout = 15000)
    void deleteBoard(@Var("boardId") String boardId);
}