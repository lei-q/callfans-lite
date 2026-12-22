package cn.callfans.admin.lite.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.MethodParameter;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.temporal.Temporal;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 平台操作目录：把平台已有业务接口整理成 AI 可搜索、可调用的「操作」。
 * <p>
 * 自动扫描 Spring MVC 的 {@code @RestController}（仅平台业务前缀，排除认证/AI/环境/更新/文件上传/二进制下载等接口），
 * 从方法签名生成参数名与 JSON Schema，同时叠加常用操作的中文说明和风险等级。
 * 所有调用仍通过 {@link PlatformApi} 带着当前登录用户凭据走平台 HTTP 接口，权限、数据范围、校验与界面一致。
 * <p>
 * 风险分级：READ 只读直接执行；DIRECT 普通可逆单条写操作直接执行并写审计；CONFIRM 删除/批量/启停/导入等需要用户确认。
 */
@Component
public class PlatformOperationCatalog {
    private static final Logger log = LoggerFactory.getLogger(PlatformOperationCatalog.class);
    static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern PATH_VAR = Pattern.compile("\\{([^}:]+)(?::[^}]*)?\\}");

    private static final List<String> ALLOWED_PREFIXES = List.of(
            "/social/", "/platform/", "/mcc/api/", "/lite/devices", "/lite/recording-settings", "/lite/task-recordings");
    private static final List<String> EXCLUDED_PREFIXES = List.of(
            "/social/lite/", "/social/lan/", "/social/feishu/", "/social/lark/", "/social/sms/");

    public enum Risk { READ, DIRECT, CONFIRM }

    public static final class Operation {
        public String id;
        public String module = "";
        public String title = "";
        public String description = "";
        public String method = "GET";
        public String pathTemplate = "";
        public String controller = "";
        public Risk risk = Risk.CONFIRM;
        public final List<String> pathParams = new ArrayList<>();
        public final List<String> queryParams = new ArrayList<>();
        public final Set<String> required = new LinkedHashSet<>();
        public final ObjectNode properties = JSON.createObjectNode();
        public boolean freeBody;

        public ObjectNode parametersSchema() {
            ObjectNode schema = JSON.createObjectNode().put("type", "object");
            ObjectNode props = schema.putObject("properties");
            props.setAll(properties.deepCopy());
            if (freeBody) schema.put("additionalProperties", true);
            if (!required.isEmpty()) {
                ArrayNode req = schema.putArray("required");
                for (String r : required) req.add(r);
            }
            return schema;
        }

        public ObjectNode brief() {
            ObjectNode o = JSON.createObjectNode();
            o.put("id", id).put("title", title).put("module", module).put("method", method).put("path", pathTemplate)
                    .put("risk", risk.name()).put("description", AiTools.clean(description, 160));
            if (!required.isEmpty()) o.put("requiredParams", String.join(",", required));
            return o;
        }

        public ObjectNode detail() {
            ObjectNode o = JSON.createObjectNode();
            o.put("id", id).put("title", title).put("module", module).put("method", method).put("path", pathTemplate)
                    .put("risk", risk.name()).put("description", AiTools.clean(description, 2000));
            o.set("parametersSchema", parametersSchema());
            ArrayNode notes = o.putArray("notes");
            notes.add("调用时把参数放进 run_operation 的 params 对象；路径参数会自动替换到 URL，查询参数拼到 query，其余字段作为 JSON 请求体。");
            if (risk == Risk.CONFIRM) notes.add("这是需要用户确认的操作，调用后返回待确认卡片，用户点确认才会执行。");
            else if (risk == Risk.DIRECT) notes.add("这是普通写操作，校验通过后会直接执行，请在回复里如实告诉用户执行结果。");
            else notes.add("这是只读查询，直接执行。");
            return o;
        }
    }

    private static final class Meta {
        final String title, description, module;
        final Risk risk;
        Meta(String title, String description, Risk risk, String module) {
            this.title = title; this.description = description; this.risk = risk; this.module = module;
        }
    }

    private final Map<String, Operation> operations = new LinkedHashMap<>();
    private final ApplicationContext context;
    private volatile boolean loaded;

    /** 手工构造（测试 / 空目录）。 */
    public PlatformOperationCatalog() { this.context = null; }

    @Autowired
    public PlatformOperationCatalog(ApplicationContext context) {
        this.context = context;
    }

    public void add(Operation op) { operations.put(op.id, op); }

    /** 应用启动完成后预热目录（日志里能看到加载数量，也避免首次对话时扫描）。 */
    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() { ensureLoaded(); }

    private void ensureLoaded() {
        if (loaded) return;
        synchronized (this) {
            if (loaded) return;
            loaded = true;
            if (context == null) return;
            try {
                RequestMappingHandlerMapping mapping;
                try {
                    mapping = context.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class);
                } catch (Exception e) {
                    Map<String, RequestMappingHandlerMapping> all = context.getBeansOfType(RequestMappingHandlerMapping.class);
                    mapping = all.isEmpty() ? null : all.values().iterator().next();
                }
                if (mapping != null) {
                    discover(mapping);
                    log.info("AI 平台操作目录已加载 {} 个操作", operations.size());
                }
            } catch (Exception e) {
                // 扫描失败不影响已有工具：目录保持为空，run_operation 会提示没有该操作
                log.warn("AI 平台操作目录扫描失败：{}", e.getClass().getSimpleName());
            }
        }
    }

    public Operation get(String id) {
        ensureLoaded();
        if (id == null) return null;
        return operations.get(id.trim());
    }

    public Collection<Operation> all() {
        ensureLoaded();
        return Collections.unmodifiableCollection(operations.values());
    }

    public List<String> modules() {
        ensureLoaded();
        Map<String, Integer> counts = new TreeMap<>();
        for (Operation o : operations.values()) counts.merge(o.module, 1, Integer::sum);
        List<String> out = new ArrayList<>();
        counts.forEach((k, v) -> out.add(k + "(" + v + ")"));
        return out;
    }

    public List<Operation> search(String query, String module, int limit) {
        ensureLoaded();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String mod = module == null ? "" : module.trim().toLowerCase(Locale.ROOT);
        List<String> tokens = q.isEmpty() ? List.of() : Arrays.asList(q.split("\\s+"));
        List<Map.Entry<Operation, Integer>> scored = new ArrayList<>();
        for (Operation o : operations.values()) {
            if (!mod.isEmpty() && !o.module.toLowerCase(Locale.ROOT).contains(mod)) continue;
            int score = 0;
            if (tokens.isEmpty()) {
                score = 1;
            } else {
                String text = (o.id + " " + o.title + " " + o.module + " " + o.method + " " + o.pathTemplate + " " + o.description).toLowerCase(Locale.ROOT);
                boolean all = true;
                for (String t : tokens) {
                    if (!text.contains(t)) { all = false; break; }
                    if (o.title.toLowerCase(Locale.ROOT).contains(t) || o.id.contains(t)) score += 4;
                    else if (o.pathTemplate.toLowerCase(Locale.ROOT).contains(t)) score += 2;
                    else score += 1;
                }
                if (!all) continue;
            }
            scored.add(Map.entry(o, score));
        }
        scored.sort((a, b) -> {
            int c = Integer.compare(b.getValue(), a.getValue());
            return c != 0 ? c : a.getKey().id.compareTo(b.getKey().id);
        });
        List<Operation> out = new ArrayList<>();
        for (var e : scored) {
            if (out.size() >= Math.max(1, limit)) break;
            out.add(e.getKey());
        }
        return out;
    }

    // ---------------- Spring MVC 扫描 ----------------

    private void discover(RequestMappingHandlerMapping mapping) {
        discoverHandlers(mapping.getHandlerMethods());
    }

    /** 扫描一组接口映射（供 Spring 启动后调用，也便于单测构造映射）。 */
    void discoverHandlers(Map<RequestMappingInfo, HandlerMethod> handlerMethods) {
        Map<String, Meta> overrides = overrides();
        Map<String, Meta> ovByKey = new HashMap<>();
        for (Map.Entry<String, Meta> e : overrides.entrySet()) ovByKey.put(e.getKey(), e.getValue());
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : handlerMethods.entrySet()) {
            RequestMappingInfo info = entry.getKey();
            HandlerMethod hm = entry.getValue();
            if (!hm.getBeanType().isAnnotationPresent(RestController.class)) continue;
            if (skipHandler(hm, info)) continue;
            Set<String> patterns = patterns(info);
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (String rawPattern : patterns) {
                if (!allowedPath(rawPattern)) continue;
                String canonical = canonicalPattern(rawPattern);
                if (canonical == null) continue;
                Set<RequestMethod> ms = methods;
                if (ms == null || ms.isEmpty()) {
                    String lower = hm.getMethod().getName().toLowerCase(Locale.ROOT);
                    ms = Set.of(isReadName(lower) ? RequestMethod.GET : RequestMethod.POST);
                }
                for (RequestMethod rm : ms) {
                    String method = rm.name();
                    Meta ov = ovByKey.get(method + " " + canonical);
                    Operation op = build(method, canonical, hm, ov);
                    if (op == null) continue;
                    if (operations.containsKey(op.id)) {
                        int n = 2;
                        while (operations.containsKey(op.id + "_" + n)) n++;
                        op.id = op.id + "_" + n;
                    }
                    operations.put(op.id, op);
                }
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static Set<String> patterns(RequestMappingInfo info) {
        try {
            if (info.getPathPatternsCondition() != null) return info.getPathPatternsCondition().getPatternValues();
            if (info.getPatternsCondition() != null) return info.getPatternsCondition().getPatterns();
        } catch (Exception ignored) { }
        return Set.of();
    }

    private static boolean allowedPath(String path) {
        if (path == null || path.isEmpty()) return false;
        boolean ok = ALLOWED_PREFIXES.stream().anyMatch(path::startsWith);
        if (!ok) return false;
        if (EXCLUDED_PREFIXES.stream().anyMatch(path::startsWith)) return false;
        if (path.contains("**") || path.contains("*")) return false;
        return true;
    }

    private static String canonicalPattern(String raw) {
        if (raw.contains("**") || raw.contains("*")) return null;
        return PATH_VAR.matcher(raw).replaceAll("{$1}");
    }

    private static boolean skipHandler(HandlerMethod hm, RequestMappingInfo info) {
        if (info.getConsumesCondition() != null) {
            for (MediaType mt : info.getConsumesCondition().getConsumableMediaTypes()) {
                if (MediaType.MULTIPART_FORM_DATA.isCompatibleWith(mt)) return true;
            }
        }
        Class<?> rt = hm.getMethod().getReturnType();
        if (rt == void.class || rt == Void.class || rt == byte[].class || rt == Resource.class
                || InputStream.class.isAssignableFrom(rt) || OutputStream.class.isAssignableFrom(rt)
                || rt.getName().startsWith("org.springframework.http.ResponseEntity")
                || rt.getName().startsWith("org.springframework.web.servlet.mvc.method.annotation.SseEmitter")
                || rt.getName().startsWith("reactor.core.publisher")) return true;
        for (MethodParameter mp : hm.getMethodParameters()) {
            Class<?> t = mp.getParameterType();
            if (MultipartFile.class.isAssignableFrom(t) || jakarta.servlet.ServletRequest.class.isAssignableFrom(t)
                    || jakarta.servlet.ServletResponse.class.isAssignableFrom(t)
                    || InputStream.class.isAssignableFrom(t) || OutputStream.class.isAssignableFrom(t)
                    || t.getName().startsWith("org.springframework.ui.Model")) return true;
        }
        return false;
    }

    private static Operation build(String method, String path, HandlerMethod hm, Meta ov) {
        try {
            Operation op = new Operation();
            op.method = method;
            op.pathTemplate = path;
            op.controller = hm.getBeanType().getSimpleName();
            op.id = operationId(method, path);
            op.module = ov != null && ov.module != null ? ov.module : moduleOf(path);
            op.title = ov != null && ov.title != null ? ov.title : hm.getBeanType().getSimpleName().replace("Controller", "") + "." + hm.getMethod().getName();
            op.description = ov != null && ov.description != null ? ov.description
                    : "平台接口 " + method + " " + path + "（" + hm.getBeanType().getSimpleName() + "." + hm.getMethod().getName() + "）";
            op.risk = ov != null && ov.risk != null ? ov.risk : classify(method, hm.getMethod().getName());

            Matcher m = PATH_VAR.matcher(path);
            while (m.find()) {
                String name = m.group(1);
                if (!op.pathParams.contains(name)) op.pathParams.add(name);
                op.required.add(name);
                if (!op.properties.has(name)) op.properties.putObject(name).put("type", "string").put("description", "路径参数 " + name);
            }
            boolean hasBody = false;
            for (MethodParameter mp : hm.getMethodParameters()) {
                PathVariable pv = mp.getParameterAnnotation(PathVariable.class);
                if (pv != null) {
                    String name = annName(pv.value(), pv.name(), mp);
                    if (!name.isEmpty() && !op.pathParams.contains(name)) op.pathParams.add(name);
                    continue;
                }
                RequestParam rp = mp.getParameterAnnotation(RequestParam.class);
                RequestBody rb = mp.getParameterAnnotation(RequestBody.class);
                if (rb != null) {
                    hasBody = true;
                    addBodySchema(op, mp.getGenericParameterType(), 0, new HashSet<>());
                    continue;
                }
                if (rp != null) {
                    String name = annName(rp.value(), rp.name(), mp);
                    if (name.isEmpty() || isIgnoredParam(mp.getParameterType())) continue;
                    if (!op.queryParams.contains(name)) op.queryParams.add(name);
                    if (!op.properties.has(name)) op.properties.set(name, schemaFor(mp.getGenericParameterType(), 0, new HashSet<>()));
                    boolean req = rp.required() && rp.defaultValue().startsWith("\n\t\t\n\t\t\n\ue000\ue001\ue002\n\t\t\t\t\n");
                    if (req) op.required.add(name);
                    continue;
                }
                Class<?> pt = mp.getParameterType();
                if (isIgnoredParam(pt)) continue;
                if (isSimple(pt)) {
                    String name = mp.getParameterName() == null ? "" : mp.getParameterName();
                    if (!name.isEmpty() && !op.properties.has(name)) {
                        op.queryParams.add(name);
                        op.properties.set(name, schemaFor(pt, 0, new HashSet<>()));
                    }
                } else if (!pt.isInterface() && !pt.getName().startsWith("java.")) {
                    // GET 查询 DTO：Spring 会把字段按 query 参数绑定
                    for (Field f : fieldsOf(pt)) {
                        String name = f.getName();
                        if (op.properties.has(name)) continue;
                        op.queryParams.add(name);
                        op.properties.set(name, schemaFor(f.getGenericType(), 0, new HashSet<>()));
                    }
                }
            }
            if (hasBody && op.properties.isEmpty()) op.freeBody = true;
            return op;
        } catch (Exception e) {
            return null;
        }
    }

    private static String annName(String v, String n, MethodParameter mp) {
        if (v != null && !v.isEmpty()) return v;
        if (n != null && !n.isEmpty()) return n;
        return mp.getParameterName() == null ? "" : mp.getParameterName();
    }

    private static boolean isIgnoredParam(Class<?> t) {
        return t == jakarta.servlet.http.HttpServletRequest.class || t == jakarta.servlet.http.HttpServletResponse.class
                || MultipartFile.class.isAssignableFrom(t) || t == org.springframework.validation.BindingResult.class
                || t.getName().startsWith("org.springframework.ui.");
    }

    private static boolean isSimple(Class<?> t) {
        return t.isPrimitive() || t == String.class || Number.class.isAssignableFrom(t) || t == Boolean.class
                || t == Character.class || t.isEnum() || Temporal.class.isAssignableFrom(t)
                || t == BigDecimal.class || t == BigInteger.class || t == Date.class
                || t.getName().startsWith("java.time.");
    }

    private static boolean isFreeType(Type t) {
        if (!(t instanceof Class<?> c)) {
            if (t instanceof ParameterizedType pt && pt.getRawType() instanceof Class<?> raw) return isFreeType(raw);
            return false;
        }
        return c == Object.class || Map.class.isAssignableFrom(c) || JsonNode.class.isAssignableFrom(c)
                || Collection.class.isAssignableFrom(c) || c.isArray() || isSimple(c);
    }

    private static void addBodySchema(Operation op, Type type, int depth, Set<Class<?>> seen) {
        if (isFreeType(type)) { op.freeBody = true; return; }
        Class<?> clazz = rawClass(type);
        if (clazz == null || isSimple(clazz) || clazz.isInterface()) { op.freeBody = true; return; }
        if (depth >= 2 || seen.contains(clazz)) { op.freeBody = true; return; }
        seen.add(clazz);
        List<Field> fields = fieldsOf(clazz);
        if (fields.isEmpty()) { op.freeBody = true; seen.remove(clazz); return; }
        int n = 0;
        for (Field f : fields) {
            if (n++ >= 60) { op.freeBody = true; break; }
            String name = f.getName();
            if (op.properties.has(name)) continue;
            ObjectNode prop = schemaFor(f.getGenericType(), depth + 1, seen);
            if (hasAnnotation(f.getAnnotations(), "NotNull") || hasAnnotation(f.getAnnotations(), "NotBlank") || hasAnnotation(f.getAnnotations(), "NotEmpty")) {
                op.required.add(name);
            }
            op.properties.set(name, prop);
        }
        seen.remove(clazz);
    }

    private static ObjectNode schemaFor(Type type, int depth, Set<Class<?>> seen) {
        ObjectNode o = JSON.createObjectNode();
        Class<?> c = rawClass(type);
        if (c == null) { o.put("type", "string"); return o; }
        if (c.isArray() || Collection.class.isAssignableFrom(c)) {
            o.put("type", "array");
            Type elem = elementType(type);
            o.set("items", elem == null ? JSON.createObjectNode().put("type", "string") : schemaFor(elem, depth + 1, seen));
            return o;
        }
        if (Map.class.isAssignableFrom(c) || JsonNode.class.isAssignableFrom(c)) {
            o.put("type", "object").put("description", "对象（键值对）");
            return o;
        }
        if (c == String.class || c == Character.class || c.isEnum()) {
            o.put("type", "string");
            if (c.isEnum()) {
                StringBuilder sb = new StringBuilder();
                for (Object e : c.getEnumConstants()) {
                    if (sb.length() > 0) sb.append(", ");
                    sb.append(e);
                }
                o.put("enum", sb.toString());
            }
            return o;
        }
        if (c == Boolean.class || c == boolean.class) { o.put("type", "boolean"); return o; }
        if (c.isPrimitive() || Number.class.isAssignableFrom(c)) {
            o.put("type", (c == double.class || c == Double.class || c == float.class || c == Float.class || c == BigDecimal.class) ? "number" : "integer");
            return o;
        }
        if (Temporal.class.isAssignableFrom(c) || c == Date.class || c.getName().startsWith("java.time.")) {
            o.put("type", "string").put("description", "日期时间字符串");
            return o;
        }
        if (depth >= 2 || seen.contains(c) || c.getName().startsWith("java.")) {
            o.put("type", "object").put("description", "对象 " + c.getSimpleName());
            return o;
        }
        o.put("type", "object");
        ObjectNode props = o.putObject("properties");
        seen.add(c);
        try {
            int n = 0;
            for (Field f : fieldsOf(c)) {
                if (n++ >= 30) break;
                props.set(f.getName(), schemaFor(f.getGenericType(), depth + 1, seen));
            }
        } finally {
            seen.remove(c);
        }
        return o;
    }

    private static Type elementType(Type type) {
        if (type instanceof ParameterizedType pt && pt.getActualTypeArguments().length > 0) return pt.getActualTypeArguments()[0];
        if (type instanceof java.lang.reflect.GenericArrayType gat) return gat.getGenericComponentType();
        if (type instanceof Class<?> c && c.isArray()) return c.getComponentType();
        return null;
    }

    private static Class<?> rawClass(Type type) {
        if (type instanceof Class<?> c) return c;
        if (type instanceof ParameterizedType pt && pt.getRawType() instanceof Class<?> c) return c;
        if (type instanceof java.lang.reflect.GenericArrayType gat) {
            Class<?> comp = rawClass(gat.getGenericComponentType());
            return comp == null ? null : java.lang.reflect.Array.newInstance(comp, 0).getClass();
        }
        return null;
    }

    private static List<Field> fieldsOf(Class<?> clazz) {
        List<Field> out = new ArrayList<>();
        Class<?> cur = clazz;
        int guard = 0;
        while (cur != null && cur != Object.class && cur != Record.class && guard++ < 8) {
            for (Field f : cur.getDeclaredFields()) {
                int mod = f.getModifiers();
                if (Modifier.isStatic(mod) || Modifier.isTransient(mod) || f.isSynthetic()) continue;
                if (f.getName().startsWith("$") || f.getName().contains("$")) continue;
                if (hasAnnotation(f.getAnnotations(), "JsonIgnore")) continue;
                if (out.stream().anyMatch(x -> x.getName().equals(f.getName()))) continue;
                out.add(f);
            }
            cur = cur.getSuperclass();
        }
        return out;
    }

    private static boolean hasAnnotation(Annotation[] anns, String simpleName) {
        for (Annotation a : anns) {
            if (a.annotationType().getSimpleName().equals(simpleName)) return true;
        }
        return false;
    }

    private static Risk classify(String method, String javaMethodName) {
        if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)) return Risk.READ;
        if (isReadName(javaMethodName == null ? "" : javaMethodName.toLowerCase(Locale.ROOT))) return Risk.READ;
        return Risk.CONFIRM;
    }

    private static boolean isReadName(String lowerName) {
        return lowerName.startsWith("get") || lowerName.startsWith("list") || lowerName.startsWith("find")
                || lowerName.startsWith("query") || lowerName.startsWith("page") || lowerName.startsWith("count")
                || lowerName.startsWith("select") || lowerName.startsWith("search") || lowerName.startsWith("detail")
                || lowerName.startsWith("check") || lowerName.startsWith("test") || lowerName.startsWith("preview")
                || lowerName.startsWith("recognize") || lowerName.startsWith("validate") || lowerName.startsWith("exists")
                || lowerName.startsWith("info") || lowerName.startsWith("tree") || lowerName.startsWith("num")
                || lowerName.startsWith("options") || lowerName.startsWith("lookup") || lowerName.startsWith("resolve")
                || lowerName.startsWith("reverse") || lowerName.startsWith("stat");
    }

    private static String operationId(String method, String path) {
        StringBuilder sb = new StringBuilder(method.toLowerCase(Locale.ROOT));
        for (String seg : path.split("/")) {
            if (seg.isEmpty()) continue;
            String s = seg.replaceAll("[{}:]", "").replaceAll("[^A-Za-z0-9_]+", "_");
            if (s.isEmpty()) continue;
            sb.append('_').append(s.toLowerCase(Locale.ROOT));
        }
        String id = sb.toString().replaceAll("_+", "_");
        return id.length() > 80 ? id.substring(0, 80) : id;
    }

    private static String moduleOf(String path) {
        if (path.startsWith("/platform/asset")) {
            if (path.contains("/proxy") || path.contains("/network") || path.contains("/dedicated-line") || path.contains("/proxy-group")) return "Platform-代理";
            if (path.contains("/account")) return "Platform-账号";
            if (path.contains("/container") || path.contains("/device") || path.contains("/lock-device") || path.contains("/top")) return "Platform-设备";
            if (path.contains("/enable") || path.contains("/check/") || path.contains("/reverse") || path.contains("/batch/unbind")) return "Platform-关联";
            return "Platform-资产";
        }
        if (path.startsWith("/platform/allocation")) return "Platform-资源分配";
        if (path.startsWith("/platform/accounts")) return "Platform-账号分配";
        if (path.startsWith("/platform/application") || path.startsWith("/platform/dynamic/form")) return "Platform-应用与任务功能";
        if (path.startsWith("/platform/config") || path.startsWith("/platform/notify")) return "Platform-配置";
        if (path.startsWith("/platform")) return "Platform-其他";
        if (path.contains("/mobile-network") || path.contains("/network")) return "网络代理";
        if (path.startsWith("/social/account") || path.startsWith("/social/accounts")) return "账号管理";
        if (path.startsWith("/social/device")) return "设备管理";
        if (path.startsWith("/social/task") || path.startsWith("/social/postTask")) return "任务管理";
        if (path.startsWith("/social/system-plan")) return "计划管理";
        if (path.startsWith("/social/application") || path.startsWith("/social/dynamic/form")) return "应用与任务功能";
        if (path.startsWith("/social/datacenter") || path.startsWith("/social/analysis")) return "数据中心";
        if (path.startsWith("/social/workstation") || path.startsWith("/social/dispatch")) return "投屏与调度";
        if (path.startsWith("/social/script") || path.startsWith("/social/upload-records")) return "脚本与素材";
        if (path.startsWith("/social/compliance")) return "合规";
        if (path.startsWith("/social/ai-plugin")) return "AI插件";
        if (path.contains("/suite") || path.contains("/group")) return "分组";
        if (path.startsWith("/social/cluster")) return "集群共享";
        if (path.startsWith("/mcc/")) return "盒子/移动端接口";
        if (path.startsWith("/lite/devices")) return "设备录入";
        if (path.startsWith("/lite/recording-settings") || path.startsWith("/lite/task-recordings")) return "任务录制";
        if (path.startsWith("/social")) return "社媒中心";
        return "其他";
    }

    private static Map<String, Meta> overrides() {
        Map<String, Meta> m = new HashMap<>();
        put(m, "POST", "/platform/asset/proxy/page", "查询代理列表", Risk.READ, "Platform-代理",
                "按 IP/绑定设备/状态/地区/分组分页查询代理池（参数：current, size, proxy, phoneIp, deviceIds, networkStatus, area(s), suiteIds, expired）；返回代理 ID、IP、端口、地区、状态、绑定设备、启用状态。");
        put(m, "POST", "/platform/asset/enable", "正式启用（绑定账号/代理并启用）", Risk.CONFIRM, "Platform-关联",
                "参数 deviceEnables: [{deviceId, deviceIp, proxyId, accountIds}]；按设备绑定账号和代理，全部成功后启用代理，任一步失败自动回滚本次改动。");
        put(m, "POST", "/platform/asset/check/account-device", "绑定前校验", Risk.READ, "Platform-关联",
                "参数 deviceEnables（同正式启用）；有风险时平台返回提示，需用户确认。");
        put(m, "POST", "/platform/asset/proxy/unbind", "解绑单个代理", Risk.CONFIRM, "Platform-代理", "参数 proxyId、assId。");
        put(m, "POST", "/platform/asset/batch/unbind-proxy", "批量解绑代理", Risk.CONFIRM, "Platform-代理", "参数 proxyIds。");
        put(m, "DELETE", "/platform/asset/batch/del-proxy", "删除代理", Risk.CONFIRM, "Platform-代理", "参数 proxyIds。");
        put(m, "POST", "/platform/asset/add/proxy-remark", "修改代理备注", Risk.DIRECT, "Platform-代理", "参数 proxyId、remark。");
        put(m, "POST", "/platform/asset/add/proxy", "新增代理", Risk.DIRECT, "Platform-代理",
                "参数为代理保存字段（ip/proxyLinkIp/proxyLinkPort/username/password/agreement/area/remark 等），具体字段可参考代理列表返回。");
        put(m, "POST", "/platform/asset/network/test", "测试代理连通性", Risk.READ, "Platform-代理", "参数 ids（代理 ID 列表）。");
        put(m, "POST", "/platform/asset/intelligent/recognition", "代理链接智能识别", Risk.READ, "Platform-代理", "参数 networkLink（代理链接）。");
        put(m, "POST", "/social/mobile-network/page", "查询网络配置", Risk.READ, "网络代理",
                "分页查询网络/代理配置（current, size, ip, phoneIp, networkStatus, proxy, deviceIds, proxyIds 等）。");
        put(m, "PUT", "/social/mobile-network/bind", "绑定网络代理到设备", Risk.CONFIRM, "网络代理",
                "参数 id（代理 ID）、phones: [{phoneId（设备 ID）, phoneIp（设备 IP）}]。");
        put(m, "PUT", "/social/mobile-network/unbind", "解绑设备网络代理", Risk.CONFIRM, "网络代理", "参数 id（代理 ID）、assIds。");
        put(m, "POST", "/social/mobile-network/proxy/update", "启用代理服务", Risk.CONFIRM, "网络代理", "参数 networkId、operationStatus: true。");
        put(m, "POST", "/social/mobile-network/proxy/disable", "停用代理服务", Risk.CONFIRM, "网络代理", "参数 networkId。");
        put(m, "POST", "/social/mobile-network/add-remark", "修改网络配置备注", Risk.DIRECT, "网络代理", "参数 networkId、remark。");
        put(m, "POST", "/social/device/page", "查询设备列表", Risk.READ, "设备管理", "分页查询设备（current, size, deviceIp, search, deviceStatus 等）。");
        put(m, "POST", "/social/account/list", "查询账号列表", Risk.READ, "账号管理", "按应用分页查询账号（current, size, appId, deviceIp 等）。");
        return m;
    }

    private static void put(Map<String, Meta> m, String method, String path, String title, Risk risk, String module, String desc) {
        m.put(method + " " + path, new Meta(title, desc, risk, module));
    }
}
