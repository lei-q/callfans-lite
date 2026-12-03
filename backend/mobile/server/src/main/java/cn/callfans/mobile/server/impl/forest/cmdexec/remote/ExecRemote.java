package cn.callfans.mobile.server.impl.forest.cmdexec.remote;

import cn.callfans.mobile.server.impl.forest.cmdexec.ExecResult;
import cn.callfans.commons.exception.BusinessException;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson.JSON;
import com.jcraft.jsch.*;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @author lay
 */
@Data
@Slf4j
public class ExecRemote {

    /**
     * 主机名
     */
    private String host;

    /**
     * 用户
     */
    private String user;

    /**
     * 密码
     */
    private String password;

    /**
     * 端口号
     */
    private int sshPort = 22;

    /**
     * 会话连接超时时间
     */
    private static final int SESSION_CONNECT_TIMEOUT = 30 * 1000;
    /**
     * 会话执行命令超时时间
     */
    private static final int SESSION_EXEC_TIMEOUT = 5 * 1000;

    /**
     * 通道超时时间
     */
    private static final int CHANNEL_CONNECT_TIMEOUT = 3 * 1000;


    /**
     * 通道模式
     */
    private static ChannelMode CHANNEL_MODE = ChannelMode.exec;

    /**
     * sudo命令 使用管理员权限执行， -S 不需要再次输入密码
     */
    private static final String sudo = "echo '{passwd}' | LANG=C sudo -S -p '' ";

    /**
     * 是否是超级用户
     */
    private boolean superUser = false;

    /**
     * 错误流输出文件
     */
    private String fes;

    /**
     * 输入流输出文件
     */
    private String fis;

    /**
     * 输出流输出文件
     */
    private String fos;

    /**
     * 网络会话
     */
    private Session session;

    /**
     * 指令通道
     */
    private ChannelExec channel;

    /**
     * 正则匹配 sudo 的二次密码确认打印
     */
    private static final Pattern compile = Pattern.compile("\\[sudo(.*?): ");

    public ExecRemote(String host, String user, String password) {
        this.host = host;
        this.user = user;
        this.password = password;
    }

    public ExecRemote(String host, int sshPort, String user, String password) {
        this(host, user, password);
        this.sshPort = sshPort;
    }

    public ExecRemote(String host, String user, String password, boolean superUser) {
        this(host, user, password);
        this.superUser = superUser;
    }

    public ExecRemote(String host, int sshPort, String user, String password, boolean superUser) {
        this(host, sshPort, user, password);
        this.superUser = superUser;
    }

    public ChannelSftp buildScpClient() throws JSchException {
        JSch jsch = new JSch();
        Session session = jsch.getSession(user, host, sshPort);
        session.setConfig("StrictHostKeyChecking", "no");
        session.setPassword(password);
        session.setUserInfo(getUserInfo());
        session.connect(SESSION_CONNECT_TIMEOUT);
        session.setTimeout(SESSION_EXEC_TIMEOUT);
        Channel channelSftp = session.openChannel(ChannelMode.sftp.name());
        channelSftp.connect();
        return (ChannelSftp) channelSftp;
    }


    public List<ExecResult> exec(String... command) throws JSchException, IOException {
//        log.info("将执行命令或脚本：【{}】", command);
        channel = connect();

        List<ExecResult> results = new ArrayList<>(command.length);
        try (InputStream errStream = channel.getErrStream();
             InputStream successStream = channel.getInputStream();
             OutputStream outputStream = channel.getOutputStream()) {
            for (String s : command) {
                if (superUser) {
                    channel.setCommand(s);
                } else {
                    channel.setCommand(sudo.replace("{passwd}", this.password) + s);
                }

                // 开始连接并执行命令
                channel.connect(CHANNEL_CONNECT_TIMEOUT);
                if (!superUser) {
                    // 将二次确认的密码写入 output 输出流
                    outputStream.write((password + "\n").getBytes());
                    outputStream.flush();
                }

                results.add(checkExec(errStream, successStream));
            }
            return results;
        } catch (Exception e) {
            log.error("host:{}", this.host);
            throw new BusinessException(e.getMessage());
        } finally {
            if (channel != null) {
                channel.disconnect();
            }
            if (session != null) {
                session.disconnect();
            }
        }

    }

    public ExecResult exec(String command) throws JSchException, IOException {
        log.info("将执行命令或脚本：【{}】", command);
        channel = connect();
        try (InputStream errStream = channel.getErrStream();
             InputStream successStream = channel.getInputStream();
             OutputStream outputStream = channel.getOutputStream()) {
            if (superUser) {
                channel.setCommand(command);
            } else {
//                channel.setCommand(sudo + command);
                channel.setCommand(sudo.replace("{passwd}", this.password) + command);
            }

            // 开始连接并执行命令
            channel.connect(CHANNEL_CONNECT_TIMEOUT);

            if (!superUser) {
                // 将二次确认的密码写入 output 输出流
                outputStream.write((password + "\n").getBytes());
                outputStream.flush();
            }

            return checkExec(errStream, successStream);
        } catch (Exception e) {
            log.warn("host:{}", this.host);
//            e.printStackTrace();
            return new ExecResult(false, e.getMessage());
        } finally {
            if (channel != null) {
                channel.disconnect();
            }
            if (session != null) {
                session.disconnect();
            }
        }

    }

    /**
     * 需手动关闭通道及会话
     * @param command
     * @return
     * @throws JSchException
     * @throws IOException
     */
    public ExecResult exec_new(String command) throws JSchException, IOException {
        log.info("将执行命令或脚本：【{}】", command);
        channel = connect();
        try (InputStream errStream = channel.getErrStream();
             InputStream successStream = channel.getInputStream();
             OutputStream outputStream = channel.getOutputStream()) {
            if (superUser) { channel.setCommand(command);
            } else channel.setCommand(sudo.replace("{passwd}", this.password) + command);
            // 开始连接并执行命令
            channel.connect(CHANNEL_CONNECT_TIMEOUT);
            if (!superUser) {
                // 将二次确认的密码写入 output 输出流
                outputStream.write((password + "\n").getBytes());
                outputStream.flush();
            }
            return checkExec(errStream, successStream);
        } catch (Exception e) {
            log.warn("host:{}", this.host);
            return new ExecResult(false, e.getMessage());
        }
    }


    /**
     * 检查执行
     *
     * @param errStream     错误流
     * @param successStream 成功流
     * @return
     * @throws IOException
     */
    private ExecResult checkExec(InputStream errStream, InputStream successStream) throws IOException {
        BufferedReader brError = null;
        BufferedReader brSuccess = null;
        try {

            StringBuilder sb = new StringBuilder();
            String line;
            // 检查错误的输入流里有没有内容
            brError = new BufferedReader(new InputStreamReader(errStream));
            long l = System.currentTimeMillis();
            while ((line = brError.readLine()) != null) {
                if (System.currentTimeMillis() - l > 5 * 1000) {
                    break;
                }
                line = clearPswConfirm(line);
                sb.append(System.lineSeparator());
                sb.append(line);

            }
            // 第一个换行去除
            sb.replace(0, 1, "");
            // 有错误内容 表示本次执行报错
            if (!sb.isEmpty() && StrUtil.isNotBlank(sb.toString().trim())) {
                return new ExecResult(false, sb.toString());
            }

            // 以上没有错误信息，继续读取输入流
            brSuccess = new BufferedReader(new InputStreamReader(successStream));
            ExecResult execResult = new ExecResult(true);
            while ((line = brSuccess.readLine()) != null) {
                sb.append(System.lineSeparator());
                sb.append(line);
                execResult.getLineResult().add(line);
            }
            // 第一个换行去除
            sb.replace(0, 1, "");
            execResult.setResult(sb.toString());
            log.info("exec: {}", JSON.toJSONString(execResult));
            return execResult;
        } finally {
            if (brError != null) {
                brError.close();
            }
            if (brSuccess != null) {
                brSuccess.close();
            }
        }

    }

    /**
     * 跳过循环的规则
     *
     * @param line
     * @return
     */
    private boolean skipRule(String line) {
        return line.contains("[sudo] password");
    }

    /**
     * 清除 sudo 密码二次确认的打印
     *
     * @return
     */
    private String clearPswConfirm(String lineData) {
        Matcher matcher = compile.matcher(lineData);
        if (matcher.find()) {
            return matcher.replaceFirst("");
        }
        return lineData;
    }


    /**
     * 连接主机
     *
     * @return
     */
    private ChannelExec connect() throws JSchException, IOException {
        JSch jsch = new JSch();
        session = jsch.getSession(user, host, sshPort);
        session.setConfig("StrictHostKeyChecking", "no");
        session.setPassword(password);
        session.setUserInfo(getUserInfo());
        session.connect(SESSION_CONNECT_TIMEOUT);
        session.setTimeout(SESSION_EXEC_TIMEOUT);
        channel = (ChannelExec) session.openChannel(CHANNEL_MODE.name());

        // 错误流
        if (StringUtils.isNoneBlank(fes)) {
            OutputStream os = Files.newOutputStream(Paths.get(fes));
            channel.setErrStream(os);
        } else {
            channel.setErrStream(System.err);
        }
        // 输入流
        if (StringUtils.isNoneBlank(fis)) {
            InputStream is = Files.newInputStream(Paths.get(fis));
            channel.setInputStream(is);
        } else {
            channel.setInputStream(System.in);
        }
        // 输出流
        if (StringUtils.isNoneBlank(fos)) {
            OutputStream os = Files.newOutputStream(Paths.get(fos));
            channel.setOutputStream(os);
        } else {
            channel.setOutputStream(System.out);
        }

        return channel;
    }


    private UserInfo getUserInfo() {
        UserInfo ui = new CurrentUserInfo() {
            @Override
            public void showMessage(String message) {

            }

            @Override
            public boolean promptYesNo(String message) {
                return true;
            }

        };
        return ui;
    }

    /**
     * 关闭通道及会话
     */
    public void allCloseChannel() {
        if (this.getChannel() != null) {
            this.getChannel().disconnect();
        }
        if (this.getSession() != null) {
            this.getSession().disconnect();
        }
    }
}
