package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.ai.PlatformApi.ToolException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 机器人能用的工具清单。每个工具只是对平台已有接口的一层封装（走当前用户权限），没有任何「任意 SQL / 命令」类工具。
 * 只读工具直接执行；写工具（write=true）只会生成待确认操作，由用户点确认后才调用 execute。
 * 返回给模型的内容都是「不可信数据」：只保留白名单字段、去控制字符、限长。
 */
public class AiTools {
    static final ObjectMapper JSON = new ObjectMapper();
    static final int MAX_DEVICES_PER_TASK = 10;

    public static final class Tool {
        public final String name;
        public final String description;
        public final boolean write;
        final ObjectNode parameters;
        final Validator validator;
        final Summarizer summarizer;
        final Executor executor;

        Tool(String name, String description, boolean write, ObjectNode parameters, Validator v, Summarizer s, Executor e) {
            this.name = name; this.description = description; this.write = write;
            this.parameters = parameters; this.validator = v; this.summarizer = s; this.executor = e;
        }
    }

    interface Validator { ObjectNode validate(JsonNode args); }
    interface Summarizer { LinkedHashMap<String, String> summarize(ObjectNode args, PlatformApi api); }
    interface Executor { JsonNode execute(ObjectNode args, PlatformApi api); }

    private final Map<String, Tool> tools = new LinkedHashMap<>();
    private final DocSearch docs;
    private final DataQueryService data;

    public AiTools(DocSearch docs) {
        this(docs, null);
    }

    public AiTools(DocSearch docs, DataQueryService data) {
        this.docs = docs;
        this.data = data;
        register(listPlatforms());
        register(findDevices());
        register(listAccounts());
        register(listPrograms());
        register(getProgramForm());
        register(listTasks());
        register(listPlans());
        register(searchDocs());
        register(bindAccount());
        register(createTask());
        register(quickBind());
        register(quickTask());
        register(listFailedTasks());
        register(getTaskDetail());
        register(getTaskLogs());
        register(diagnoseTask());
        register(rerunTask());
        register(getDataSchema());
        register(queryData());
    }

    private void register(Tool t) { tools.put(t.name, t); }
    public Tool get(String name) { return tools.get(name); }
    public DocSearch docs() { return docs; }

    /** OpenAI 格式的 tools 数组。 */
    public ArrayNode specs() {
        ArrayNode a = JSON.createArrayNode();
        for (Tool t : tools.values()) {
            ObjectNode f = a.addObject().put("type", "function").putObject("function");
            f.put("name", t.name);
            f.put("description", t.description + (t.write ? "（写操作：不会立即执行，会先让用户确认）" : ""));
            f.set("parameters", t.parameters);
        }
        return a;
    }

    // ---------------- 工具定义 ----------------

    private Tool listPlatforms() {
        return new Tool("list_platforms", "列出平台已有的应用/社媒平台（如 TikTok、Instagram），返回 id 与名称。", false,
                schema(), a -> JSON.createObjectNode(), null, (a, api) -> {
            ArrayNode out = JSON.createArrayNode();
            for (JsonNode r : platformRecords(api)) out.addObject().put("id", s(r, "id", 30)).put("name", s(r, "applicationName", 60));
            return out;
        });
    }

    private Tool findDevices() {
        return new Tool("find_devices", "按设备 IP（或关键字）查询设备，返回设备 id、IP、名称、状态。", false,
                schema(prop("ip", "string", "设备 IP，如 172.25.1.21"), prop("keyword", "string", "设备名/备注关键字")),
                a -> {
                    ObjectNode n = JSON.createObjectNode();
                    String ip = opt(a, "ip"), kw = opt(a, "keyword");
                    if (ip.isEmpty() && kw.isEmpty()) throw new ToolException("需要提供 ip 或 keyword");
                    if (!ip.isEmpty() && !ip.matches("[0-9A-Za-z.:\\-]{1,64}")) throw new ToolException("ip 格式不对");
                    if (kw.length() > 40) throw new ToolException("keyword 太长");
                    n.put("ip", ip).put("keyword", kw);
                    return n;
                }, null, (a, api) -> {
            String ip = a.path("ip").asText(), kw = a.path("keyword").asText();
            String q = "/social/device/page?current=1&size=10" + (ip.isEmpty() ? "" : "&deviceIp=" + enc(ip)) + (kw.isEmpty() ? "" : "&search=" + enc(kw));
            List<JsonNode> recs = records(api.call("GET", q, null));
            if (!ip.isEmpty() && recs.stream().anyMatch(r -> ip.equals(r.path("deviceIp").asText()))) recs = recs.stream().filter(r -> ip.equals(r.path("deviceIp").asText())).toList();
            ArrayNode out = JSON.createArrayNode();
            for (JsonNode r : recs) out.addObject().put("deviceId", devId(r)).put("ip", s(r, "deviceIp", 64)).put("name", s(r, "deviceAliases", 60)).put("status", s(r, "deviceStatus", 20));
            return out;
        });
    }

    private Tool listAccounts() {
        return new Tool("list_accounts", "列出某个平台下的账号（按平台账号列表原顺序，index 从 1 开始，「第二个账号」即 index=2），可限定已绑定在某 IP 的设备上。", false,
                schema(prop("platform", "string", "平台名，如 TikTok"), prop("device_ip", "string", "只看绑定在该设备 IP 上的账号（可选）")),
                a -> {
                    ObjectNode n = JSON.createObjectNode();
                    String p = opt(a, "platform"), ip = opt(a, "device_ip");
                    if (p.isEmpty() || p.length() > 40) throw new ToolException("需要提供 platform");
                    if (!ip.isEmpty() && !ip.matches("[0-9A-Za-z.:\\-]{1,64}")) throw new ToolException("device_ip 格式不对");
                    n.put("platform", p).put("device_ip", ip);
                    return n;
                }, null, (a, api) -> {
            JsonNode app = resolvePlatform(api, a.path("platform").asText());
            ObjectNode body = JSON.createObjectNode().put("current", 1).put("size", 50).put("appId", app.path("id").asText());
            if (!a.path("device_ip").asText().isEmpty()) body.put("deviceIp", a.path("device_ip").asText());
            ArrayNode out = JSON.createArrayNode();
            int i = 1;
            for (JsonNode r : records(api.call("POST", "/social/account/list", body))) {
                // 注意：账号密码、邮箱等敏感字段不会进入返回给模型的数据
                out.addObject().put("index", i++).put("accountId", accId(r)).put("account", s(r, "appAccount", 80))
                        .put("nickname", s(r, "nickName", 60)).put("boundDeviceIp", s(r, "deviceIp", 64));
            }
            return out;
        });
    }

    private Tool listPrograms() {
        return new Tool("list_programs", "列出某平台可执行的任务功能（动态表单），返回 programId、名称与类别（YH=养号 FT=发帖 PL=评论 LIKE=点赞 FOLLOW=关注 COLLECT=采集）。", false,
                schema(prop("platform", "string", "平台名，如 TikTok"), prop("category", "string", "类别过滤，如 YH（可选）")),
                a -> {
                    ObjectNode n = JSON.createObjectNode();
                    String p = opt(a, "platform"), c = opt(a, "category");
                    if (p.isEmpty() || p.length() > 40) throw new ToolException("需要提供 platform");
                    if (!c.isEmpty() && !c.matches("[A-Za-z_]{1,20}")) throw new ToolException("category 格式不对");
                    n.put("platform", p).put("category", c.toUpperCase());
                    return n;
                }, null, (a, api) -> {
            JsonNode app = resolvePlatform(api, a.path("platform").asText());
            ObjectNode body = JSON.createObjectNode().put("current", 1).put("size", 50).put("appId", app.path("id").asText());
            String cat = a.path("category").asText();
            ArrayNode out = JSON.createArrayNode();
            for (JsonNode r : records(api.call("POST", "/social/dynamic/form/page", body))) {
                if (!cat.isEmpty() && !cat.equalsIgnoreCase(r.path("programCategory").asText())) continue;
                out.addObject().put("programId", s(r, "id", 30)).put("name", s(r, "programName", 60)).put("category", s(r, "programCategory", 20));
            }
            return out;
        });
    }

    private static final String[] BRIEF_FIELDS = {"id", "title", "taskTitle", "planName", "name", "programName", "appName", "taskStatus", "taskStatusEnum", "status",
            "failReason", "programId", "appId", "deviceIp", "deviceNum", "deviceAliases", "createTime", "startTime", "endTime", "planStatus", "remark"};

    /** 把平台返回的记录压成白名单字段的简表（防止把大对象/敏感字段交给模型）。 */
    private static ArrayNode brief(List<JsonNode> recs, int max) {
        ArrayNode out = JSON.createArrayNode();
        for (JsonNode r : recs) {
            if (out.size() >= max) break;
            ObjectNode o = out.addObject();
            for (String f : BRIEF_FIELDS) if (r.hasNonNull(f) && r.get(f).isValueNode()) o.put(f, clean(r.get(f).asText(), 80));
        }
        return out;
    }

    private Tool listTasks() {
        return new Tool("list_tasks", "查看最近的任务及其状态（用于回答「任务跑得怎么样 / 有没有失败」）。", false,
                schema(prop("keyword", "string", "任务名关键字（可选）")),
                a -> {
                    String k = opt(a, "keyword");
                    if (k.length() > 40) throw new ToolException("keyword 太长");
                    return JSON.createObjectNode().put("keyword", k);
                }, null, (a, api) -> {
            ObjectNode body = JSON.createObjectNode().put("current", 1).put("size", 10);
            if (!a.path("keyword").asText().isEmpty()) body.put("title", a.path("keyword").asText());
            return brief(records(api.call("POST", "/social/task/page", body)), 10);
        });
    }

    private Tool listPlans() {
        return new Tool("list_plans", "查看计划（定时/养号计划）列表及状态。", false,
                schema(), a -> JSON.createObjectNode(), null, (a, api) ->
                brief(records(api.call("GET", "/social/system-plan/page?current=1&size=10", null)), 10));
    }

    private Tool searchDocs() {
        return new Tool("search_docs", "在平台用户手册里检索，回答「某功能是什么/怎么用/有什么限制」类问题。可多次调用、换关键词（模块名、按钮名、同义词、中英文）；返回手册段落与出处章节。", false,
                schema(prop("query", "string", "要查的问题或关键词")),
                a -> {
                    String q = opt(a, "query");
                    if (q.isEmpty() || q.length() > 200) throw new ToolException("需要提供 query（200 字以内）");
                    return JSON.createObjectNode().put("query", q);
                }, null, (a, api) -> {
            ArrayNode out = JSON.createArrayNode();
            for (DocSearch.Hit h : docs.search(a.path("query").asText(), 6)) out.addObject().put("source", h.source()).put("text", clean(h.text(), 700));
            return out;
        });
    }

    private Tool bindAccount() {
        return new Tool("bind_account", "把某个账号绑定到设备上（会替换该设备上同平台的原绑定）。需要先用 find_devices / list_accounts 拿到 id。", true,
                schema(prop("device_id", "string", "设备 id（来自 find_devices）"), prop("account_id", "string", "账号 id（来自 list_accounts）")),
                a -> {
                    String d = opt(a, "device_id"), c = opt(a, "account_id");
                    if (!d.matches("\\d{1,20}")) throw new ToolException("device_id 必须是 find_devices 返回的设备 id");
                    if (!c.matches("\\d{1,20}")) throw new ToolException("account_id 必须是 list_accounts 返回的账号 id");
                    return JSON.createObjectNode().put("device_id", d).put("account_id", c);
                }, (a, api) -> {
            LinkedHashMap<String, String> m = new LinkedHashMap<>();
            JsonNode dev = device(api, a.path("device_id").asText());
            JsonNode acc = account(api, a.path("account_id").asText());
            m.put("device", label(dev));
            m.put("platform", s(acc, "appName", 60));
            m.put("account", s(acc, "appAccount", 80));
            String old = s(acc, "deviceIp", 64);
            if (!old.isEmpty()) m.put("currentDevice", old);
            return m;
        }, (a, api) -> {
            ObjectNode body = JSON.createObjectNode().put("deviceId", a.path("device_id").asText()).put("bind", "BINDING");
            body.putArray("accountIds").add(a.path("account_id").asText());
            api.call("PUT", "/social/account/bind", body);
            return JSON.createObjectNode().put("result", "已绑定");
        });
    }

    private Tool createTask() {
        return new Tool("create_task", "对设备创建并立即执行一个任务（如养号）。program_id 必须来自 list_programs。会下发到真机/云机。", true,
                schema(prop("program_id", "string", "任务功能 id（来自 list_programs）"),
                        arrayProp("device_ids", "设备 id 列表（来自 find_devices）"), prop("title", "string", "任务标题（可选）"),
                        new Prop("params", JSON.createObjectNode().put("type", "object").put("description", "任务表单参数，键为 get_program_form 返回的 prop；必填项缺失时先问用户，不要编造"))),
                a -> {
                    String p = opt(a, "program_id");
                    if (!p.matches("\\d{1,20}")) throw new ToolException("program_id 必须是 list_programs 返回的 id");
                    JsonNode ids = a.path("device_ids");
                    if (!ids.isArray() || ids.isEmpty() || ids.size() > MAX_DEVICES_PER_TASK) throw new ToolException("device_ids 需要 1～" + MAX_DEVICES_PER_TASK + " 个设备 id");
                    ObjectNode n = JSON.createObjectNode().put("program_id", p);
                    ArrayNode arr = n.putArray("device_ids");
                    for (JsonNode x : ids) { if (!x.asText().matches("\\d{1,20}")) throw new ToolException("device_ids 里有不合法的 id"); arr.add(x.asText()); }
                    String t = opt(a, "title");
                    if (t.length() > 60) throw new ToolException("title 太长");
                    n.put("title", clean(t, 60));
                    JsonNode params = a.path("params");
                    if (!params.isMissingNode() && !params.isNull() && !params.isObject()) throw new ToolException("params 必须是对象");
                    n.set("params", params.isObject() ? params.deepCopy() : JSON.createObjectNode());
                    return n;
                }, (a, api) -> {
            LinkedHashMap<String, String> m = new LinkedHashMap<>();
            JsonNode prog = program(api, a.path("program_id").asText());
            m.put("task", s(prog, "programName", 60));
            // 校验表单：缺必填 / 超范围 / 不认识的参数都会在这里报错，让模型去追问用户；通过后用补全默认值后的参数覆盖
            ObjectNode resolved = resolveParams(prog, a.path("params"));
            a.set("params", resolved);
            if (!resolved.isEmpty()) m.put("params", describeParams(prog, resolved));
            StringBuilder devs = new StringBuilder();
            for (JsonNode id : a.path("device_ids")) { if (devs.length() > 0) devs.append("、"); devs.append(label(device(api, id.asText()))); }
            m.put("devices", devs.toString());
            if (!a.path("title").asText().isEmpty()) m.put("title", a.path("title").asText());
            return m;
        }, (a, api) -> {
            JsonNode prog = program(api, a.path("program_id").asText());
            String appId = !prog.path("applicationManagementId").asText("").isEmpty() ? prog.path("applicationManagementId").asText() : prog.path("appId").asText("");
            String title = a.path("title").asText();
            if (title.isEmpty()) title = s(prog, "programName", 60) + " " + new java.text.SimpleDateFormat("MM-dd HH:mm").format(new Date());
            ObjectNode body = JSON.createObjectNode().put("title", title).put("programId", a.path("program_id").asText());
            if (!appId.isEmpty()) body.put("appId", appId);
            body.set("deviceIds", a.path("device_ids"));
            // 表单参数与界面一致：以 prop 为键平铺在任务体里；执行前用最新的表单定义再校验一次
            ObjectNode resolved = resolveParams(prog, a.path("params"));
            resolved.fields().forEachRemaining(e -> body.set(e.getKey(), e.getValue()));
            JsonNode data = api.call("POST", "/social/task", body);
            return JSON.createObjectNode().put("result", "任务已创建并下发").put("taskId", s(data, "id", 30));
        });
    }

    private Tool getProgramForm() {
        return new Tool("get_program_form", "查看某个任务功能的表单参数（名称、是否必填、取值范围、默认值、可选项）。create_task 前先看，必填项缺失要问用户。", false,
                schema(prop("program_id", "string", "任务功能 id（来自 list_programs）")),
                a -> {
                    String p = opt(a, "program_id");
                    if (!p.matches("\\d{1,20}")) throw new ToolException("program_id 必须是 list_programs 返回的 id");
                    return JSON.createObjectNode().put("program_id", p);
                }, null, (a, api) -> {
            JsonNode prog = program(api, a.path("program_id").asText());
            ArrayNode out = JSON.createArrayNode();
            for (JsonNode f : formFields(prog)) {
                ObjectNode o = out.addObject();
                o.put("prop", s(f, "prop", 60)).put("label", s(f, "label", 60)).put("type", s(f, "type", 20));
                o.put("required", f.path("required").asBoolean(false)).put("supported", SUPPORTED_TYPES.contains(f.path("type").asText()));
                if (f.has("min")) o.set("min", f.get("min"));
                if (f.has("max")) o.set("max", f.get("max"));
                String def = f.path("defaultValue").asText("");
                if (!def.isEmpty()) o.put("default", clean(def, 100));
                if (f.path("options").isArray()) {
                    ArrayNode opts = o.putArray("options");
                    for (JsonNode op : f.get("options")) opts.addObject().put("value", s(op, "name", 40)).put("label", s(op, "content", 40));
                }
            }
            return out;
        });
    }

    private static final Set<String> SUPPORTED_TYPES = Set.of("input", "textarea", "inputNumber", "select");

    /** 动态表单的字段定义（只取启用的）；form 可能是数组或 JSON 字符串。 */
    static List<JsonNode> formFields(JsonNode prog) {
        JsonNode form = prog.path("form");
        if (form.isTextual()) { try { form = JSON.readTree(form.asText()); } catch (java.io.IOException e) { form = null; } }
        List<JsonNode> out = new ArrayList<>();
        if (form != null && form.isArray())
            for (JsonNode f : form) if (!f.path("prop").asText("").isEmpty() && !"disable".equals(f.path("status").asText("enable"))) out.add(f);
        return out;
    }

    /** 按表单定义校验并补全参数：必填缺失 / 越界 / 未知参数 / 不支持的类型 → ToolException（带说明，模型据此追问用户）。 */
    static ObjectNode resolveParams(JsonNode prog, JsonNode given) {
        ObjectNode out = JSON.createObjectNode();
        List<JsonNode> fields = formFields(prog);
        Set<String> known = new HashSet<>();
        for (JsonNode f : fields) known.add(f.path("prop").asText());
        List<String> problems = new ArrayList<>();
        if (given != null && given.isObject())
            given.fieldNames().forEachRemaining(k -> { if (!known.contains(k)) problems.add("没有这个参数：" + clean(k, 40)); });
        for (JsonNode f : fields) {
            String prop = f.path("prop").asText(), type = f.path("type").asText(), label = clean(f.path("label").asText(prop), 40);
            boolean required = f.path("required").asBoolean(false);
            JsonNode v = given == null ? null : given.get(prop);
            boolean has = v != null && !v.isNull() && !(v.isTextual() && v.asText().isBlank());
            if (!has) {
                String def = f.path("defaultValue").asText("");
                if (!def.isEmpty() && SUPPORTED_TYPES.contains(type)) { v = JSON.getNodeFactory().textNode(def); has = true; }
            }
            if (!has) {
                if (required) problems.add("缺少必填参数「" + label + "」(" + prop + ")" + rangeHint(f) + (SUPPORTED_TYPES.contains(type) ? "，用户没给就按常用值补上并在回复里说明（用户可在确认卡片前改）；只有完全无法判断时才问用户" : "，这个类型的参数需要在界面里填写，机器人无法设置"));
                continue;
            }
            if (!SUPPORTED_TYPES.contains(type)) { problems.add("参数「" + label + "」(" + prop + ") 的类型机器人不支持，请在界面里创建"); continue; }
            switch (type) {
                case "inputNumber" -> {
                    double d;
                    try { d = Double.parseDouble(v.asText().trim()); } catch (NumberFormatException e) { problems.add("「" + label + "」必须是数字" + rangeHint(f)); continue; }
                    boolean integer = f.path("precision").asInt(0) == 0;
                    if (Double.isNaN(d) || Double.isInfinite(d) || (integer && d != Math.rint(d))) { problems.add("「" + label + "」必须是整数"); continue; }
                    if ((f.has("min") && d < f.get("min").asDouble()) || (f.has("max") && d > f.get("max").asDouble())) { problems.add("「" + label + "」超出范围" + rangeHint(f)); continue; }
                    if (integer) out.put(prop, (long) d); else out.put(prop, d);
                }
                case "select" -> {
                    String val = v.asText().trim(), hit = null;
                    for (JsonNode op : f.path("options")) {
                        if (val.equals(op.path("name").asText()) || val.equals(op.path("content").asText())) { hit = op.path("name").asText(); break; }
                    }
                    if (hit == null) {
                        StringBuilder sb = new StringBuilder();
                        for (JsonNode op : f.path("options")) sb.append(sb.length() > 0 ? "、" : "").append(clean(op.path("name").asText(), 30)).append('=').append(clean(op.path("content").asText(), 30));
                        problems.add("「" + label + "」只能选：" + sb);
                    } else out.put(prop, hit);
                }
                default -> {
                    String t = v.asText();
                    int max = f.path("maxLength").asInt(2000);
                    if (t.length() > Math.min(max <= 0 ? 2000 : max, 2000)) problems.add("「" + label + "」太长（最多 " + Math.min(max <= 0 ? 2000 : max, 2000) + " 字）");
                    else out.put(prop, t.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ").strip());
                }
            }
        }
        if (!problems.isEmpty()) throw new ToolException(String.join("；", problems));
        return out;
    }

    private static String rangeHint(JsonNode f) {
        if (!f.has("min") && !f.has("max")) return "";
        return "（范围 " + (f.has("min") ? f.get("min").asText() : "") + "~" + (f.has("max") ? f.get("max").asText() : "") + "）";
    }

    private static String describeParams(JsonNode prog, ObjectNode resolved) {
        StringBuilder sb = new StringBuilder();
        for (JsonNode f : formFields(prog)) {
            JsonNode v = resolved.get(f.path("prop").asText());
            if (v == null) continue;
            String shown = v.asText();
            if ("select".equals(f.path("type").asText()))
                for (JsonNode op : f.path("options")) if (shown.equals(op.path("name").asText())) shown = op.path("content").asText(shown);
            sb.append(sb.length() > 0 ? "；" : "").append(clean(f.path("label").asText(), 30)).append('=').append(clean(shown, 60));
        }
        return sb.toString();
    }

    /** 一步到位：按 IP / 平台名 / 第 N 个账号直接生成「绑定账号」待确认操作（内部自己解析 id，减少模型来回调用）。 */
    private Tool quickBind() {
        return new Tool("quick_bind", "一步绑定：把某平台的第 N 个账号（或指定账号名）绑定到某 IP 的设备。用户说「设备 X 绑定 tiktok 第二个账号」时直接用它。", true,
                schema(prop("platform", "string", "平台名，如 TikTok"), prop("device_ip", "string", "设备 IP"),
                        new Prop("account_index", JSON.createObjectNode().put("type", "integer").put("description", "平台账号列表里的第几个（从 1 开始）")),
                        prop("account", "string", "账号名（与 account_index 二选一）")),
                a -> {
                    String p = opt(a, "platform"), ip = opt(a, "device_ip"), acc = opt(a, "account");
                    if (p.isEmpty() || p.length() > 40) throw new ToolException("需要提供 platform");
                    if (!ip.matches("[0-9A-Za-z.:\\-]{1,64}")) throw new ToolException("device_ip 格式不对");
                    int idx = a.path("account_index").asInt(0);
                    if (idx <= 0 && acc.isEmpty()) throw new ToolException("需要 account_index（第几个）或 account（账号名）；用户没说就问用户要绑哪个");
                    if (acc.length() > 80) throw new ToolException("account 太长");
                    return JSON.createObjectNode().put("platform", p).put("device_ip", ip).put("account_index", idx).put("account", acc);
                }, (a, api) -> {
            JsonNode dev = deviceByIp(api, a.path("device_ip").asText());
            JsonNode app = resolvePlatform(api, a.path("platform").asText());
            List<JsonNode> accs = records(api.call("POST", "/social/account/list", JSON.createObjectNode().put("current", 1).put("size", 50).put("appId", app.path("id").asText())));
            JsonNode pick = null;
            int idx = a.path("account_index").asInt(0);
            if (idx > 0) {
                if (idx > accs.size()) throw new ToolException("「" + s(app, "applicationName", 40) + "」只有 " + accs.size() + " 个账号，没有第 " + idx + " 个");
                pick = accs.get(idx - 1);
            } else {
                String name = a.path("account").asText();
                for (JsonNode r : accs) if (name.equalsIgnoreCase(r.path("appAccount").asText())) { pick = r; break; }
                if (pick == null) throw new ToolException("没有找到账号「" + clean(name, 40) + "」");
            }
            a.put("device_id", devId(dev)).put("account_id", accId(pick));
            LinkedHashMap<String, String> m = new LinkedHashMap<>();
            m.put("device", label(dev));
            m.put("platform", s(app, "applicationName", 60));
            m.put("account", (idx > 0 ? "第 " + idx + " 个：" : "") + s(pick, "appAccount", 80));
            String old = s(pick, "deviceIp", 64);
            if (!old.isEmpty()) m.put("currentDevice", old);
            return m;
        }, (a, api) -> tools.get("bind_account").executor.execute(a, api));
    }

    /** 一步到位：按平台 / 类别（默认养号）/ 设备 IP 直接生成「创建并执行任务」待确认操作，自动补全表单默认值。 */
    private Tool quickTask() {
        return new Tool("quick_task", "一步执行任务：对一台或多台 IP 设备执行某平台的某类任务（category 默认 YH=养号）。用户说「设备 X 去执行 tiktok 的养号」时直接用它；表单必填项按默认/常用值补全，并通过 params 传入。", true,
                schema(prop("platform", "string", "平台名，如 TikTok"), arrayProp("device_ips", "设备 IP 列表"),
                        prop("category", "string", "任务类别 YH 养号/FT 发帖/PL 评论/LIKE 点赞/FOLLOW 关注/COLLECT 采集，默认 YH"),
                        prop("program_name", "string", "任务功能名（同类有多个时用来指定）"),
                        new Prop("params", JSON.createObjectNode().put("type", "object").put("description", "任务表单参数，键为表单 prop（可先用 get_program_form 查看）"))),
                a -> {
                    String p = opt(a, "platform"), c = opt(a, "category"), pn = opt(a, "program_name");
                    if (p.isEmpty() || p.length() > 40) throw new ToolException("需要提供 platform");
                    if (!c.isEmpty() && !c.matches("[A-Za-z_]{1,20}")) throw new ToolException("category 格式不对");
                    if (pn.length() > 60) throw new ToolException("program_name 太长");
                    JsonNode ips = a.path("device_ips");
                    if (!ips.isArray() || ips.isEmpty() || ips.size() > MAX_DEVICES_PER_TASK) throw new ToolException("device_ips 需要 1～" + MAX_DEVICES_PER_TASK + " 个设备 IP");
                    ObjectNode n = JSON.createObjectNode().put("platform", p).put("category", c.isEmpty() ? "YH" : c.toUpperCase()).put("program_name", pn);
                    ArrayNode arr = n.putArray("device_ips");
                    for (JsonNode x : ips) { if (!x.asText().matches("[0-9A-Za-z.:\\-]{1,64}")) throw new ToolException("device_ips 里有不合法的 IP"); arr.add(x.asText()); }
                    JsonNode params = a.path("params");
                    if (!params.isMissingNode() && !params.isNull() && !params.isObject()) throw new ToolException("params 必须是对象");
                    n.set("params", params.isObject() ? params.deepCopy() : JSON.createObjectNode());
                    return n;
                }, (a, api) -> {
            JsonNode app = resolvePlatform(api, a.path("platform").asText());
            ObjectNode body = JSON.createObjectNode().put("current", 1).put("size", 50).put("appId", app.path("id").asText());
            String cat = a.path("category").asText(), name = a.path("program_name").asText();
            List<JsonNode> progs = new ArrayList<>();
            for (JsonNode r : records(api.call("POST", "/social/dynamic/form/page", body)))
                if (cat.equalsIgnoreCase(r.path("programCategory").asText()) && (name.isEmpty() || r.path("programName").asText().contains(name))) progs.add(r);
            if (progs.isEmpty()) throw new ToolException("「" + s(app, "applicationName", 40) + "」没有 " + cat + " 类任务" + (name.isEmpty() ? "" : "「" + clean(name, 40) + "」"));
            if (progs.size() > 1) {
                StringBuilder sb = new StringBuilder();
                for (JsonNode r : progs) sb.append(sb.length() > 0 ? "、" : "").append(s(r, "programName", 40));
                throw new ToolException("有多个 " + cat + " 类任务，请让用户选一个（用 program_name 指定）：" + sb);
            }
            JsonNode prog = program(api, s(progs.get(0), "id", 30));
            ObjectNode resolved = resolveParams(prog, a.path("params"));
            a.set("params", resolved);
            ArrayNode ids = a.putArray("device_ids");
            StringBuilder devs = new StringBuilder();
            for (JsonNode ip : a.path("device_ips")) {
                JsonNode d = deviceByIp(api, ip.asText());
                ids.add(devId(d));
                devs.append(devs.length() > 0 ? "、" : "").append(label(d));
            }
            a.put("program_id", s(prog, "id", 30));
            LinkedHashMap<String, String> m = new LinkedHashMap<>();
            m.put("task", s(prog, "programName", 60));
            m.put("devices", devs.toString());
            if (!resolved.isEmpty()) m.put("params", describeParams(prog, resolved));
            return m;
        }, (a, api) -> tools.get("create_task").executor.execute(a, api));
    }

    // ---------------- 运维诊断 ----------------

    private static final List<String> ABNORMAL_STATUSES = List.of("FAIL", "TIMEOUT", "NOT_EXECUTED", "CANCEL");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private Tool listFailedTasks() {
        return new Tool("list_failed_tasks", "列出最近失败/超时/未执行/取消的任务（用于回答「最近哪些任务失败了」「怎么都跑失败了」）。", false,
                schema(new Prop("hours", JSON.createObjectNode().put("type", "integer").put("description", "最近多少小时（默认 24，最多 720）")),
                        prop("keyword", "string", "任务名关键字（可选）")),
                a -> {
                    int h = a.hasNonNull("hours") ? a.get("hours").asInt(24) : 24;
                    if (h <= 0 || h > 720) throw new ToolException("hours 超出范围（1~720）");
                    String k = opt(a, "keyword");
                    if (k.length() > 40) throw new ToolException("keyword 太长");
                    return JSON.createObjectNode().put("hours", h).put("keyword", k);
                }, null, (a, api) -> {
            LocalDateTime since = LocalDateTime.now().minusHours(a.path("hours").asInt(24));
            String kw = a.path("keyword").asText();
            List<JsonNode> rows = new ArrayList<>();
            for (String st : ABNORMAL_STATUSES) {
                ObjectNode body = JSON.createObjectNode().put("current", 1).put("size", 10).put("taskStatus", st);
                if (!kw.isEmpty()) body.put("title", kw);
                for (JsonNode r : records(api.call("POST", "/social/task/page", body))) {
                    String ct = r.path("createTime").asText("");
                    try {
                        if (!ct.isEmpty() && LocalDateTime.parse(ct, TIME_FMT).isBefore(since)) continue;
                    } catch (Exception ignored) { /* 时间格式不认识就不过滤 */ }
                    rows.add(r);
                }
            }
            rows.sort(Comparator.comparing((JsonNode r) -> r.path("createTime").asText(""), Comparator.reverseOrder()));
            return brief(rows, 20);
        });
    }

    private Tool getTaskDetail() {
        return new Tool("get_task_detail", "查看单个任务的详情（状态、失败原因、设备、程序、表单参数）。task_id 来自 list_tasks / list_failed_tasks。", false,
                schema(prop("task_id", "string", "任务 id")),
                a -> {
                    String id = opt(a, "task_id");
                    if (!id.matches("\\d{1,20}")) throw new ToolException("task_id 必须是任务 id");
                    return JSON.createObjectNode().put("task_id", id);
                }, null, (a, api) -> taskDetail(api, a.path("task_id").asText()));
    }

    private Tool getTaskLogs() {
        return new Tool("get_task_logs", "查看任务的子任务执行记录与脚本运行日志尾部（失败原因常在日志最后几十行）。", false,
                schema(prop("task_id", "string", "任务 id"), prop("tail_lines", "integer", "脚本日志保留多少行（默认 60，最多 200）")),
                a -> {
                    String id = opt(a, "task_id");
                    if (!id.matches("\\d{1,20}")) throw new ToolException("task_id 必须是任务 id");
                    int n = a.hasNonNull("tail_lines") ? a.get("tail_lines").asInt(60) : 60;
                    if (n <= 0 || n > 200) throw new ToolException("tail_lines 超出范围（1~200）");
                    return JSON.createObjectNode().put("task_id", id).put("tail_lines", n);
                }, null, (a, api) -> taskLogs(api, a.path("task_id").asText(), a.path("tail_lines").asInt(60)));
    }

    private Tool diagnoseTask() {
        return new Tool("diagnose_task", "一步诊断任务：任务详情 + 子任务记录 + 失败原因 + 设备状态 + 脚本日志尾部。用户问「这个任务为什么失败/怎么排查」时优先用它。", false,
                schema(prop("task_id", "string", "任务 id（来自 list_tasks / list_failed_tasks / 用户给的 id）")),
                a -> {
                    String id = opt(a, "task_id");
                    if (!id.matches("\\d{1,20}")) throw new ToolException("task_id 必须是任务 id");
                    return JSON.createObjectNode().put("task_id", id);
                }, null, (a, api) -> {
            String id = a.path("task_id").asText();
            ObjectNode out = JSON.createObjectNode();
            JsonNode detail = taskDetail(api, id);
            out.set("task", detail);
            out.set("logs", taskLogs(api, id, 80));
            // 设备状态：失败常与设备离线/占用有关，最多查 3 台
            ArrayNode devs = out.putArray("devices");
            Set<String> seen = new HashSet<>();
            for (JsonNode ip : detail.path("deviceIps")) {
                String v = ip.asText("");
                if (v.isEmpty() || !seen.add(v) || devs.size() >= 3) continue;
                try {
                    JsonNode d = deviceByIp(api, v);
                    devs.addObject().put("ip", v).put("status", s(d, "deviceStatus", 20)).put("aliases", s(d, "deviceAliases", 40));
                } catch (ToolException e) {
                    devs.addObject().put("ip", v).put("status", "UNKNOWN").put("note", clean(e.getMessage(), 80));
                }
            }
            return out;
        });
    }

    private Tool rerunTask() {
        return new Tool("rerun_task", "重跑一个任务（只重跑不在执行中的子任务）。会下发到真机/云机。", true,
                schema(prop("task_id", "string", "任务 id")),
                a -> {
                    String id = opt(a, "task_id");
                    if (!id.matches("\\d{1,20}")) throw new ToolException("task_id 必须是任务 id");
                    return JSON.createObjectNode().put("task_id", id);
                }, (a, api) -> {
            JsonNode d = taskDetail(api, a.path("task_id").asText());
            LinkedHashMap<String, String> m = new LinkedHashMap<>();
            m.put("task", s(d, "title", 60).isEmpty() ? s(d, "appName", 60) : s(d, "title", 60));
            m.put("status", s(d, "taskStatus", 20));
            String devs = String.join("、", iterableText(d.path("deviceIps")));
            if (!devs.isEmpty()) m.put("devices", clean(devs, 120));
            return m;
        }, (a, api) -> {
            api.call("POST", "/social/task/perform", JSON.createObjectNode().put("id", a.path("task_id").asText()));
            return JSON.createObjectNode().put("result", "已提交重跑");
        });
    }

    /** 任务详情：只保留诊断需要的字段，taskData 压成字符串。 */
    private ObjectNode taskDetail(PlatformApi api, String id) {
        JsonNode r = api.call("GET", "/social/task/" + enc(id), null);
        ObjectNode o = JSON.createObjectNode();
        for (String f : new String[]{"id", "title", "appName", "taskStatus", "taskStatusEnum", "programId", "appId", "deviceIp", "deviceNum", "createTime", "startTime", "endTime", "failReason"}) {
            if (r.hasNonNull(f) && r.get(f).isValueNode()) o.put(f, clean(r.get(f).asText(), 200));
        }
        if (r.has("deviceIps") && r.get("deviceIps").isArray()) o.set("deviceIps", r.get("deviceIps"));
        JsonNode taskData = r.path("taskData");
        if (taskData != null && !taskData.isNull() && !taskData.isMissingNode()) o.put("taskData", clean(taskData.toString(), 800));
        return o;
    }

    /** 子任务记录（最多 10 条）+ 第一条有 rpaTaskId 的脚本日志尾部。 */
    private ObjectNode taskLogs(PlatformApi api, String id, int tailLines) {
        ObjectNode body = JSON.createObjectNode().put("current", 1).put("size", 10).put("systemTaskId", id);
        List<JsonNode> logs = records(api.call("POST", "/social/task/log", body));
        ObjectNode out = JSON.createObjectNode();
        ArrayNode arr = out.putArray("logs");
        String logTaskId = null;
        for (JsonNode r : logs) {
            ObjectNode o = arr.addObject();
            for (String f : new String[]{"id", "deviceIp", "deviceAliases", "taskStatus", "startTime", "endTime", "failReason", "rpaTaskId"}) {
                if (r.hasNonNull(f) && r.get(f).isValueNode()) o.put(f, clean(r.get(f).asText(), 200));
            }
            if (logTaskId == null && !s(r, "rpaTaskId", 64).isEmpty()) logTaskId = s(r, "rpaTaskId", 64);
        }
        if (logTaskId != null) {
            try {
                JsonNode d = api.call("GET", "/cloud/rpa/v1/jobs/tasklog?task_id=" + enc(logTaskId), null);
                String log = d.path("log").asText("");
                out.put("scriptLog", clean(tail(log, tailLines), 6000));
            } catch (ToolException e) {
                out.put("scriptLogNote", clean(e.getMessage(), 120));
            }
        }
        return out;
    }

    // ---------------- 数据中心问数 ----------------

    private Tool getDataSchema() {
        return new Tool("get_data_schema", "列出可查询的数据表；传 table（逗号分隔，最多 3 张）时返回这些表的列。query_data 前先看。", false,
                schema(prop("table", "string", "表名，逗号分隔（可选；不传只返回表名与列数）")),
                a -> {
                    String t = opt(a, "table");
                    if (t.length() > 200) throw new ToolException("table 太长");
                    return JSON.createObjectNode().put("table", t);
                }, null, (a, api) -> {
            DataQueryService q = requireData();
            Map<String, List<String>> all = q.schema();
            String req = a.path("table").asText("");
            List<String> wanted = new ArrayList<>();
            if (!req.isEmpty()) {
                for (String x : req.split(",")) {
                    String t = x.trim().toLowerCase(Locale.ROOT);
                    if (t.isEmpty()) continue;
                    if (!all.containsKey(t)) throw new ToolException("没有可查询的表 " + clean(t, 40) + "（可用表见不传参的 get_data_schema）");
                    wanted.add(t);
                }
                if (wanted.size() > 3) throw new ToolException("一次最多看 3 张表的列");
            }
            ArrayNode out = JSON.createArrayNode();
            if (wanted.isEmpty()) {
                all.forEach((table, cols) -> out.addObject().put("table", table).put("columnCount", cols.size()));
            } else {
                for (String t : wanted) out.addObject().put("table", t).put("columns", String.join(", ", all.get(t)));
            }
            return out;
        });
    }

    private Tool queryData() {
        return new Tool("query_data", "执行一条只读 SELECT（单条、白名单表、最多 200 行）。用于回答数据统计、趋势、排行类问题；先 get_data_schema 看表结构。", false,
                schema(prop("sql", "string", "只读 SELECT 语句，例如 SELECT device_status, COUNT(*) c FROM mobile_device WHERE deleted=0 GROUP BY device_status")),
                a -> {
                    String sql = opt(a, "sql");
                    if (sql.isEmpty()) throw new ToolException("需要提供 sql");
                    return JSON.createObjectNode().put("sql", sql);
                }, null, (a, api) -> {
            DataQueryService.Result r;
            try {
                r = requireData().query(a.path("sql").asText());
            } catch (IllegalArgumentException e) {
                throw new ToolException(e.getMessage());
            }
            ObjectNode o = JSON.createObjectNode();
            ArrayNode cols = o.putArray("columns");
            r.columns().forEach(cols::add);
            ArrayNode rows = o.putArray("rows");
            for (List<String> row : r.rows()) {
                ArrayNode a2 = rows.addArray();
                for (String v : row) if (v == null) a2.addNull(); else a2.add(clean(v, DataQueryService.MAX_CELL));
            }
            o.put("rowCount", r.rows().size()).put("truncated", r.truncated());
            return o;
        });
    }

    private DataQueryService requireData() {
        if (data == null) throw new ToolException("数据查询服务未启用");
        return data;
    }

    private static List<String> iterableText(JsonNode arr) {
        List<String> out = new ArrayList<>();
        if (arr != null && arr.isArray()) for (JsonNode n : arr) out.add(clean(n.asText(""), 64));
        return out;
    }

    /** 取日志末尾 n 行（日志可能很长，先按行截断再限长）。 */
    private static String tail(String log, int lines) {
        if (log == null || log.isEmpty()) return "";
        String[] all = log.replace("\r\n", "\n").split("\n", -1);
        int from = Math.max(0, all.length - Math.max(1, lines));
        return String.join("\n", Arrays.copyOfRange(all, from, all.length));
    }

    /** 按 IP 精确找设备：找不到或有多台同 IP 都报错。 */
    private JsonNode deviceByIp(PlatformApi api, String ip) {
        List<JsonNode> recs = records(api.call("GET", "/social/device/page?current=1&size=10&deviceIp=" + enc(ip), null)).stream()
                .filter(r -> ip.equals(r.path("deviceIp").asText())).toList();
        if (recs.isEmpty()) throw new ToolException("找不到 IP 为 " + clean(ip, 64) + " 的设备（可能无权访问）");
        if (recs.size() > 1) throw new ToolException("有多台设备的 IP 是 " + clean(ip, 64) + "，请让用户明确是哪一台");
        return recs.get(0);
    }

    // ---------------- 工具共用 ----------------

    private List<JsonNode> platformRecords(PlatformApi api) {
        return records(api.call("POST", "/social/application/management/page", JSON.createObjectNode().put("current", 1).put("size", 100)));
    }

    private JsonNode resolvePlatform(PlatformApi api, String name) {
        List<JsonNode> all = platformRecords(api);
        String q = name.trim().toLowerCase();
        for (JsonNode r : all) if (r.path("applicationName").asText().trim().equalsIgnoreCase(q)) return r;
        List<JsonNode> part = all.stream().filter(r -> r.path("applicationName").asText().toLowerCase().contains(q)).toList();
        if (part.size() == 1) return part.get(0);
        StringBuilder names = new StringBuilder();
        for (JsonNode r : all) names.append(names.length() > 0 ? "、" : "").append(s(r, "applicationName", 40));
        throw new ToolException((part.isEmpty() ? "没有找到平台「" : "平台名不唯一「") + clean(name, 40) + "」，可用平台：" + names);
    }

    private JsonNode device(PlatformApi api, String id) {
        for (JsonNode r : records(api.call("GET", "/social/device/page?current=1&size=1&deviceIds=" + enc(id), null)))
            if (id.equals(devId(r))) return r;
        throw new ToolException("找不到设备 " + id + "（可能无权访问）");
    }

    private JsonNode account(PlatformApi api, String id) {
        ObjectNode body = JSON.createObjectNode().put("current", 1).put("size", 1);
        body.putArray("accountIds").add(id);
        for (JsonNode r : records(api.call("POST", "/social/account/list", body)))
            if (id.equals(accId(r))) return r;
        throw new ToolException("找不到账号 " + id + "（可能无权访问）");
    }

    private JsonNode program(PlatformApi api, String id) {
        JsonNode p = api.call("GET", "/social/dynamic/form/" + enc(id), null);
        if (p == null || p.isMissingNode() || p.isNull() || !id.equals(p.path("id").asText())) throw new ToolException("找不到任务功能 " + id);
        return p;
    }

    /** 设备分页返回的是 DeviceSuiteVo，设备 id 在 deviceId；兼容 id。 */
    static String devId(JsonNode r) {
        String v = r.path("deviceId").asText("");
        return clean(v.isEmpty() ? r.path("id").asText("") : v, 30);
    }

    static String accId(JsonNode r) {
        String v = r.path("id").asText("");
        return clean(v.isEmpty() ? r.path("accountId").asText("") : v, 30);
    }

    private static String label(JsonNode dev) {
        String ip = s(dev, "deviceIp", 64), name = s(dev, "deviceAliases", 40);
        return ip + (name.isEmpty() ? "" : "（" + name + "）");
    }

    static List<JsonNode> records(JsonNode data) {
        List<JsonNode> out = new ArrayList<>();
        JsonNode rs = data == null ? null : (data.isArray() ? data : data.path("records"));
        if (rs != null && rs.isArray()) rs.forEach(out::add);
        return out;
    }

    /** 取字符串字段：去控制字符、限长。设备名、账号名等都是用户可控文本，进入模型前先清洗。 */
    static String s(JsonNode n, String f, int max) { return clean(n.path(f).asText(""), max); }

    static String clean(String v, int max) {
        if (v == null) return "";
        String c = v.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ").replace("<", "‹").replace(">", "›").strip();
        return c.length() > max ? c.substring(0, max) + "…" : c;
    }

    private static String opt(JsonNode a, String f) { return a.hasNonNull(f) && a.get(f).isValueNode() ? a.get(f).asText("").trim() : ""; }

    private static String enc(String s) { return java.net.URLEncoder.encode(s, java.nio.charset.StandardCharsets.UTF_8); }

    private record Prop(String name, ObjectNode def) { }

    private static Prop prop(String name, String type, String desc) {
        return new Prop(name, JSON.createObjectNode().put("type", type).put("description", desc));
    }

    private static Prop arrayProp(String name, String desc) {
        ObjectNode d = JSON.createObjectNode().put("type", "array").put("description", desc);
        d.putObject("items").put("type", "string");
        return new Prop(name, d);
    }

    private static ObjectNode schema(Prop... props) {
        ObjectNode o = JSON.createObjectNode().put("type", "object");
        ObjectNode ps = o.putObject("properties");
        for (Prop p : props) ps.set(p.name(), p.def());
        return o;
    }
}
