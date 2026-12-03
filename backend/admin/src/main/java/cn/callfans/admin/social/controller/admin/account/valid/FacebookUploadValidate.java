package cn.callfans.admin.social.controller.admin.account.valid;

import cn.callfans.commons.exception.BusinessException;
import cn.hutool.core.util.StrUtil;
import org.springframework.web.multipart.MultipartFile;

/**
 * @author lay
 */
public class FacebookUploadValidate extends UploadValidateAbstract {
    @Override
    public boolean valid(Object obj) {
        validator.globalValid(obj)
                .append(new Validator(() -> {
                    System.out.println("执行facebook 校验");
                    MultipartFile file = (MultipartFile) obj;
                    if (validateImg(file) && file.getSize() > 1024 * 1024 * 25) {
                        throw new BusinessException("单个图片不能超过 25MB");
                    }
                    return true;
                }));

        return validator.doChain();
    }

    /**
     * 判断是否是图片
     *
     * @param file
     * @return
     */
    private boolean validateImg(MultipartFile file) {
        return StrUtil.endWith(file.getOriginalFilename(), "png")
                || StrUtil.endWith(file.getOriginalFilename(), "jpg")
                || StrUtil.endWith(file.getOriginalFilename(), "jpeg");
    }

}
