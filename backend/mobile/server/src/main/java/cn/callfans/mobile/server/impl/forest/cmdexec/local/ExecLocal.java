package cn.callfans.mobile.server.impl.forest.cmdexec.local;


import cn.callfans.mobile.server.impl.forest.cmdexec.ExecResult;
import lombok.extern.slf4j.Slf4j;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 本地命令执行工具。
 *
 * <p>改造点（2026-11-16）：</p>
 * <ol>
 *   <li>错误流与标准流并行读取。改造前先读 stderr 再读 stdout，一旦 stderr 有输出就直接返回，
 *       stdout 管道写满后子进程会阻塞、父进程又已返回，最终表现为「命令迟迟不结束」；</li>
 *   <li>新增带超时的执行入口，超时后先 {@code destroy} 再 {@code destroyForcibly}，
 *       避免设备离线时 adb 命令无限挂起。</li>
 * </ol>
 *
 * <p>无超时的旧入口保持原有语义（stderr 有输出即视为失败），供存量调用方继续使用。</p>
 *
 * @author lay
 */
@Slf4j
public class ExecLocal {

    /**
     * bash 命令字
     */
    private static final String BASH_COMMAND = "sh";

    private static final String SPACE = " ";

    /**
     * 进程被销毁后等待其退出并回收输出的最长时间（毫秒）
     */
    private static final long DESTROY_WAIT_MILLIS = 2000L;

    /**
     * 流读取线程池：与命令执行线程解耦，防止子进程输出把执行线程卡死
     */
    private static final ExecutorService STREAM_READER_POOL = Executors.newCachedThreadPool(new ThreadFactory() {
        private final AtomicInteger index = new AtomicInteger();

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "exec-local-reader-" + index.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    });

    /**
     * 执行本地 shell 命令（不设超时）
     * @param command 命令数组
    <pre>
    eg: 执行命令ls -ll
    参数则需要传入：{"ls","-ll"}
    </pre>
     * @return
     * @throws IOException
     */
    public ExecResult execCommand(String... command) throws IOException {
        return execCommand(0L, command);
    }

    /**
     * 执行本地 shell 命令（带超时）
     *
     * @param timeoutMillis 超时时间（毫秒），小于等于 0 表示不限制
     * @param command       命令数组
     * @return 执行结果，超时时 {@code timeout=true}、{@code states=false}
     * @throws IOException 进程启动失败
     */
    public ExecResult execCommand(long timeoutMillis, String... command) throws IOException {
        ProcessBuilder processBuilder = new ProcessBuilder(command);
        // start执行命令
        return checkExec(processBuilder.start(), timeoutMillis, false);
    }

    /**
     * 执行本地命令，stdout/stderr 合并读取，按进程退出码判定成败。
     *
     * <p>adb 判定成功与否看的是退出码：成功时也可能往 stderr 打「adb server 版本不匹配」之类的
     * 提示，用「stderr 非空即失败」会误判。改机这类 adb 链路请使用本方法。</p>
     *
     * @param command       命令字符串，按空白切分
     * @param timeoutMillis 超时时间（毫秒），小于等于 0 表示不限制
     * @return 执行结果，超时时 {@code timeout=true}、{@code states=false}
     * @throws IOException 进程启动失败
     */
    public ExecResult execCommandMerged(String command, long timeoutMillis) throws IOException {
        if (command == null || command.isBlank()) {
            return new ExecResult(Boolean.FALSE, "命令为空");
        }
        String[] subCommand = command.trim().split("\\s+");
        ProcessBuilder processBuilder = new ProcessBuilder(subCommand);
        processBuilder.redirectErrorStream(true);
        return checkExec(processBuilder.start(), timeoutMillis, true);
    }

    /**
     * 执行本地 shell 命令（不设超时）
     * @param command 命令数组
    <pre>
    eg: 执行命令ls -ll
    参数则需要传入：{"ls","-ll"}
    </pre>
     * @return
     * @throws IOException
     */
    public ExecResult execCommand(String command) throws IOException {
        return execCommand(command, 0L);
    }

    /**
     * 执行本地 shell 命令（带超时）
     *
     * @param command       命令字符串，按空格切分
     * @param timeoutMillis 超时时间（毫秒），小于等于 0 表示不限制
     * @return 执行结果
     * @throws IOException 进程启动失败
     */
    public ExecResult execCommand(String command, long timeoutMillis) throws IOException {
        log.info("执行本地 shell 命令：【{}】，超时：{}ms", command, timeoutMillis);
        String[] subCommand = command.split(SPACE);
        return execCommand(timeoutMillis, subCommand);
    }

    /**
     * 执行本地脚本文件（不设超时）
     * @param scriptPath 脚本文件路径
     * @return
     * @throws IOException
     */
    public ExecResult execScript(String scriptPath) throws IOException {
        return execScript(scriptPath, 0L);
    }

    /**
     * 执行本地脚本文件（带超时）
     *
     * @param scriptPath    脚本文件路径
     * @param timeoutMillis 超时时间（毫秒），小于等于 0 表示不限制
     * @return 执行结果
     * @throws IOException 进程启动失败
     */
    public ExecResult execScript(String scriptPath, long timeoutMillis) throws IOException {
        ProcessBuilder processBuilder = new ProcessBuilder();
        processBuilder.command(BASH_COMMAND, scriptPath);
        // start执行命令
        return checkExec(processBuilder.start(), timeoutMillis, false);
    }

    /**
     * 检查执行：并行读取 stdout/stderr，按超时等待进程结束，超时强制销毁。
     *
     * @param process       已启动的进程
     * @param timeoutMillis 超时时间（毫秒），小于等于 0 表示不限制
     * @param merged        true=stderr 已合并到 stdout，按退出码判定成败
     * @return 执行结果
     */
    private ExecResult checkExec(Process process, long timeoutMillis, boolean merged) {
        Future<String> errorFuture = merged ? null : STREAM_READER_POOL.submit(() -> readStream(process.getErrorStream()));
        Future<String> outputFuture = STREAM_READER_POOL.submit(() -> readStream(process.getInputStream()));
        try {
            if (timeoutMillis > 0) {
                boolean finished;
                try {
                    finished = process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    destroy(process);
                    return new ExecResult(Boolean.FALSE, "命令执行被中断", false);
                }
                if (!finished) {
                    log.warn("本地命令执行超时({}ms)，强制终止进程", timeoutMillis);
                    destroy(process);
                    String errorText = merged ? getQuietly(outputFuture) : getQuietly(errorFuture);
                    String message = "命令执行超时(" + timeoutMillis + "ms)，已强制终止进程";
                    if (errorText != null && !errorText.isBlank()) {
                        message = message + "：" + errorText.trim();
                    }
                    return new ExecResult(Boolean.FALSE, message, true);
                }
            } else {
                try {
                    process.waitFor();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    destroy(process);
                    return new ExecResult(Boolean.FALSE, "命令执行被中断", false);
                }
            }

            if (merged) {
                String output = getQuietly(outputFuture);
                int exitCode;
                try {
                    exitCode = process.exitValue();
                } catch (IllegalThreadStateException e) {
                    exitCode = -1;
                }
                if (exitCode != 0) {
                    log.warn("本地命令退出码非 0({})：{}", exitCode, output);
                }
                return new ExecResult(exitCode == 0, output);
            }

            // 检查错误的输入流里有没有内容
            String errorText = getQuietly(errorFuture);
            if (errorText != null && !errorText.isBlank()) {
                // 有错误内容 表示本次执行报错
                return new ExecResult(Boolean.FALSE, errorText);
            }
            // 以上没有错误信息，返回标准输出
            return new ExecResult(Boolean.TRUE, getQuietly(outputFuture));
        } finally {
            closeQuietly(process.getInputStream());
            closeQuietly(process.getErrorStream());
        }
    }

    /**
     * 读取一个流到字符串，行间用换行符拼接（保持原有 result 文案格式）。
     */
    private String readStream(InputStream inputStream) {
        StringWriter writer = new StringWriter();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, Charset.defaultCharset()))) {
            String line;
            boolean first = true;
            while ((line = reader.readLine()) != null) {
                if (!first) {
                    writer.write(System.lineSeparator());
                }
                writer.write(line);
                first = false;
            }
        } catch (IOException e) {
            log.warn("读取本地命令输出失败：{}", e.getMessage());
        }
        return writer.toString();
    }

    /**
     * 最多等待销毁回收时间后取流内容，取不到返回空串。
     */
    private String getQuietly(Future<String> future) {
        if (future == null) {
            return "";
        }
        try {
            return future.get(DESTROY_WAIT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 先正常销毁，等待超时后强制终止。
     */
    private void destroy(Process process) {
        process.destroy();
        try {
            if (!process.waitFor(DESTROY_WAIT_MILLIS, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        }
    }

    private void closeQuietly(InputStream inputStream) {
        try {
            inputStream.close();
        } catch (IOException ignored) {
            // 进程已结束时关闭流失败可忽略
        }
    }
}
