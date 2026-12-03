package cn.callfans.social.api.config.api.dto.forest.body;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class SysUserDTO {
    private List<String> userIds;
    private String keyword;;
}
