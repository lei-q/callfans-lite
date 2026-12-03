package cn.callfans.mobile.server.impl.forest.client;

import lombok.Data;

import java.io.File;

/**
 * 环境参数
 *
 * @author lay
 */
@Data
public class EnvProperty {
    /**
     * 节点用户
     */
    private String nodeUser = "inkfish";
    /**
     * 节点密码
     */
    private String nodePsw = "iot123456";

    /**
     * 占位符
     */
    private static final String PLACEHOLDER_HOME = "{home}";
    /**
     * 占位符
     */
    private static final String PLACEHOLDER_SYSTEM = "{system}";

    /**
     * adb 根路径
     */
    public static final String ADB_ROOT_PATH = String.format("%s/adb/%s/adb", PLACEHOLDER_HOME, PLACEHOLDER_SYSTEM);

    /**
     * adb use/bin/下
     */
    public static final String ADB_PATH = "adb";

    /**
     * 编译cmd
     *
     * @param cmdPattern
     * @return
     */
    public static String compile(String cmdPattern) {
        // 修改adb为环境变量中
        return ADB_PATH + cmdPattern;
//        if (SystemUtil.isLinux()) {

//        }

//        String sysOs = SystemUtil.osShortName();
//        // 根路径
//        String root = System.getProperty("user.dir");
//
//        // 外部的adb脚本文件绝对路径
//        String filePath = ADB_ROOT_PATH
//                .replace(PLACEHOLDER_HOME, root)
//                .replace(PLACEHOLDER_SYSTEM, sysOs);
//        // 外部的adb脚本文件绝对路径存在，则优先使用
//        if (new File(filePath).exists()) {
//            return filePath + cmdPattern;
//        }
//        // 外部的adb脚本文件绝对路径不存在，使用 classpath 下的 adb
//        else {
//            return ADB_ROOT_PATH
//                    .replace(PLACEHOLDER_HOME, ".")
//                    .replace(PLACEHOLDER_SYSTEM, sysOs)
//                    + cmdPattern;
//        }
    }

    /**
     * 编译cmd
     *
     * @param cmdPattern
     * @return
     */
    public static String compile(String cmdPattern, String... param) {

        String cmdCompileUnfinished = compile(cmdPattern);

        for (String p : param) {
            cmdCompileUnfinished = cmdCompileUnfinished.replace(cmdCompileUnfinished.substring(cmdCompileUnfinished.indexOf("{"), cmdCompileUnfinished.indexOf("}") + 1), p);
        }

        return cmdCompileUnfinished;

    }

    /**
     * 多参数解析
     * @param cmdPattern
     * @param param
     * @return
     */
    public static String multiParam(String cmdPattern, String... param){

        for (String p : param) {
            if(!cmdPattern.contains("{") || !cmdPattern.contains("}")){
                break;
            }
            cmdPattern = cmdPattern.replace(cmdPattern.substring(cmdPattern.indexOf("{"), cmdPattern.indexOf("}") + 1), p);
        }

        return cmdPattern;
    }
}

