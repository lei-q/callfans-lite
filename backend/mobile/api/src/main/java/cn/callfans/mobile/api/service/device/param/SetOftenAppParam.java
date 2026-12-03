package cn.callfans.mobile.api.service.device.param;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;
import lombok.experimental.Accessors;

import java.util.List;

@Data
@Builder
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class SetOftenAppParam extends BaseEntity {

    private List<String> filePathIds;

}
