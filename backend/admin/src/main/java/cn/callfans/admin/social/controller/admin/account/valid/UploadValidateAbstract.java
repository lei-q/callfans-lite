package cn.callfans.admin.social.controller.admin.account.valid;

import cn.callfans.commons.exception.BusinessException;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.map.ReferenceConcurrentMap;
import cn.hutool.core.util.ReferenceUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.web.multipart.MultipartFile;

import java.lang.reflect.InvocationTargetException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * @author lay
 */
@Slf4j
public abstract class UploadValidateAbstract {


    protected Validator validator = new Validator();

    private static Map<String, Class<UploadValidateAbstract>> validateAbstracts;


    private static <T> List<Class<T>> getSubclasses(String packageName) {
        List<Class<T>> subclasses = new ArrayList<>();
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(UploadValidateAbstract.class));
        for (BeanDefinition beanDefinition : scanner.findCandidateComponents(packageName)) {
            try {
                Class<T> cls = (Class<T>) Class.forName(beanDefinition.getBeanClassName());
                subclasses.add(cls);
            } catch (ClassNotFoundException e) {
                log.error("出现了严重错误：", e);
            }
        }
        return subclasses;
    }


    public static UploadValidateAbstract validater(String appName) throws NoSuchMethodException, InvocationTargetException, InstantiationException, IllegalAccessException {

        Class<UploadValidateAbstract> uploadValidateAbstractClass;

        if (CollUtil.isNotEmpty(validateAbstracts)) {
            uploadValidateAbstractClass = validateAbstracts.get(StringUtils.lowerCase(appName));

        } else {
            Optional<List<Class<UploadValidateAbstract>>> subclassesOptional = Optional.of(getSubclasses(UploadValidateAbstract.class.getPackageName()));
            List<Class<UploadValidateAbstract>> subclasses = subclassesOptional.get();
            validateAbstracts = subclasses.stream().collect(Collectors.toMap(
                    key -> StringUtils.lowerCase(StrUtil.subBefore(key.getSimpleName(), "UploadValidate", false)),
                    vaule -> vaule,
                    (o1, o2) -> o1,
                    () -> new ReferenceConcurrentMap<>(new ConcurrentHashMap<>(8), ReferenceUtil.ReferenceType.SOFT))
            );

            if (CollUtil.isEmpty(validateAbstracts)) {
                throw new BusinessException("请添加 app 发帖上传验证逻辑");
            }
            uploadValidateAbstractClass = validateAbstracts.get(StringUtils.lowerCase(appName));
        }

        if (Objects.isNull(uploadValidateAbstractClass)) {
            throw new BusinessException("请添加 app 发帖上传验证逻辑");
        }

        return uploadValidateAbstractClass.getDeclaredConstructor((Class<?>[]) null).newInstance((Object[]) null);
    }


    public abstract boolean valid(Object obj);

    public static class Validator {

        public BooleanSupplier supplier;

        private Validator() {

            supplier = () -> {
                System.out.println("执行初始校验默认返回真");
                return true;
            };
        }

        /**
         * 全局验证
         *
         * @param param 校验对象
         * @return
         */
        public Validator globalValid(Object param) {
            this.append(new Validator(() -> {
                System.out.println("执行全局校验");
                        MultipartFile file = (MultipartFile) param;
                        if (StrUtil.endWith(file.getOriginalFilename(), "gif") && file.getSize() > 1024 * 1024 * 15) {
                            throw new BusinessException("上传 GIF 文件不能超过 15MB");
                        }
                        return true;
                    }));
            return this.next;
        }

        public Validator(BooleanSupplier supplier) {
            this.supplier = supplier;
        }


        private Validator next;

        public Validator append(Validator validator) {
            this.next = validator;

            return next;
        }

        public boolean doChain() {
            if (Objects.nonNull(supplier) && !supplier.getAsBoolean()) {
                return false;
            }
            if (Objects.nonNull(next)) {
                return next.doChain();
            }
            return true;
        }
    }
}
