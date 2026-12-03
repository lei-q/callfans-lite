package cn.callfans.mobile.server.impl.forest.client.monitor;

import com.jcraft.jsch.SftpProgressMonitor;
import lombok.extern.slf4j.Slf4j;

import java.text.NumberFormat;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Slf4j
public class SftpMonitor implements SftpProgressMonitor, Runnable{

    private long maxCount = 0;// 文件的总大小
    public long startTime = 0L;
    private long uploaded = 0;
    private boolean isScheduled = false;
    ScheduledExecutorService executorService;

    public SftpMonitor(long maxCount) {
        this.maxCount = maxCount;
        count(this.maxCount);
    }

    @Override
    public void init(int op, String src, String dest, long max) {
        log.info("开始上传文件：" + src + "至远程：" + dest + "文件总大小:" + maxCount
                / 1024 + "KB");
        startTime = System.currentTimeMillis();
    }

    @Override
    public boolean count(long count) {
        if (!isScheduled) {
            createTread();
        }
        uploaded += count;
        if (count > 0) {
            return true;
        }
        return false;
    }

    @Override
    public void end() {
        log.info("文件传输结束");
        stop();
    }

    @Override
    public void run() {
        NumberFormat format = NumberFormat.getPercentInstance();
        format.setMaximumFractionDigits(2);
        format.setMinimumFractionDigits(2);
        String value = format.format((uploaded / (double) maxCount));
        log.info("已传输：" + uploaded / 1024 + "KB,传输进度：" + value);
        if (uploaded == maxCount) {
            stop();
            long endTime = System.currentTimeMillis();
            log.info("传输完成！用时：" + (endTime - startTime) / 1000 + "s");
        }
    }


    /**
     * 创建一个线程每隔一定时间，输出一下上传进度
     */
    public void createTread() {
        executorService = Executors.newSingleThreadScheduledExecutor();
        // 1秒钟后开始执行，每2杪钟执行一次
        executorService.scheduleWithFixedDelay(this, 1, 2, TimeUnit.SECONDS);
        isScheduled = true;
    }

    /**
     * 停止方法
     */
    public void stop() {
        boolean isShutdown = executorService.isShutdown();
        if (!isShutdown) {
            executorService.shutdown();
        }
    }
}
