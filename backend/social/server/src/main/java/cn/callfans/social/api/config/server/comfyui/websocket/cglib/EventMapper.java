package cn.callfans.social.api.config.server.comfyui.websocket.cglib;

import cn.callfans.social.api.config.server.comfyui.websocket.anno.Path;
import cn.callfans.social.api.config.server.comfyui.websocket.event.AbstractEvent;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cglib.proxy.Enhancer;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 事件匹配
 */
@Slf4j
public class EventMapper {

    /**
     * 按 path 匹配对象的事件实现类
     * @param path
     * @param consumer
     * @throws ClassNotFoundException
     */
    public void mapping(String path, BiConsumer<AbstractEvent, Method> consumer) throws ClassNotFoundException, NoSuchMethodException {

        log.info("2 匹配事件路径：{}", path);

        List<Class<?>> classesInPackage = getClassesInPackage("cn.callfans.social.api.config.server.comfyui.websocket.event");

        Class<?> clazz = fillerClass(classesInPackage, path);

        Enhancer enhancer = new Enhancer();

        // 设置被代理类的父类
        enhancer.setSuperclass(clazz);

        // 设置方法拦截器
        enhancer.setCallback(new MyMethodInterceptor());

        // 创建代理对象
        AbstractEvent proxy = (AbstractEvent) enhancer.create();

        Method method = fillerMethod(clazz, path);

        consumer.accept(proxy, method);
    }

    private Method fillerMethod(Class<?> clazz, String path) throws NoSuchMethodException {

        String methodSymbol = getMethodSymbol(path);

        return Arrays.stream(ReflectUtil.getMethods(clazz)).filter(method -> {
            Path annotation = method.getAnnotation(Path.class);
            if(annotation == null){
                return false;
            }
            return StrUtil.equals(annotation.value(), methodSymbol);
        }).findFirst().orElseThrow(NoSuchMethodException::new);
    }

    private Class<?> fillerClass(List<Class<?>> classesInPackage, String path) throws ClassNotFoundException {

        String eventSymbol = getEventSymbol(path);
        return classesInPackage.stream().filter(aClass -> {

            Path annotation = aClass.getAnnotation(Path.class);
            if(annotation == null){

                return false;
            }

            return StrUtil.equals(annotation.value(), eventSymbol);
        }).findFirst().orElseThrow(ClassNotFoundException::new);
    }

    private static String getEventSymbol(String filePath) {
        Pattern pattern = Pattern.compile("/([^/]+)");
        Matcher matcher = pattern.matcher(filePath);
        if (matcher.find()) {
            return matcher.group();
        }
        return null;
    }
    private static String getMethodSymbol(String filePath) {
        String eventSymbol = getEventSymbol(filePath);

        return StrUtil.replace(filePath, eventSymbol, "");
    }

    public static void main(String[] args) {
        String methodSymbol = getMethodSymbol("/fsd/3223/fdsafasd");
        System.out.println("methodSymbol = " + methodSymbol);
    }


    public static List<Class<?>> getClassesInPackage(String basePackage) {
        List<Class<?>> classes = new ArrayList<>();

        try {
            // 创建资源解析器
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();

            // 构建资源路径
            String resourcePath = "classpath*:" + basePackage.replace(".", "/") + "/**/*.class";

            // 获取资源
            Resource[] resources = resolver.getResources(resourcePath);

            // 创建元数据读取器工厂
            MetadataReaderFactory readerFactory = new CachingMetadataReaderFactory(resolver);

            for (Resource resource : resources) {
                MetadataReader reader = readerFactory.getMetadataReader(resource);
                String className = reader.getClassMetadata().getClassName();
                classes.add(Class.forName(className));
            }
        } catch (IOException | ClassNotFoundException e) {
            e.printStackTrace();
        }

        return classes;
    }

}
