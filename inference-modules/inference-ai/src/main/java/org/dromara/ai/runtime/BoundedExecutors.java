package org.dromara.ai.runtime;

import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.*;

/**
 * 有界线程池管理器 - 实现背压控制
 * 替代无界的CompletableFuture.runAsync，避免任务堆积
 *
 * @author zhanggaoxue
 * @since 2025-12-30
 */
@Slf4j
public class BoundedExecutors {
    
    /**
     * DB操作线程池（低优先级，队列有界）
     */
    private final ExecutorService dbExecutor;
    
    /**
     * 告警通知线程池（中优先级）
     */
    private final ExecutorService notifyExecutor;
    
    /**
     * OSS上传线程池（低优先级）
     */
    private final ExecutorService ossExecutor;
    
    /**
     * 统计任务线程池（可合并，最低优先级）
     */
    private final ExecutorService statsExecutor;
    
    public BoundedExecutors() {
        // DB线程池：2核心，4最大，队列50，满了丢弃最旧
        dbExecutor = new ThreadPoolExecutor(
            2, 4, 60, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(50),
            new ThreadFactory() {
                private int count = 0;
                @Override
                public Thread newThread(Runnable r) {
                    return new Thread(r, "DB-Worker-" + (++count));
                }
            },
            new ThreadPoolExecutor.DiscardOldestPolicy()
        );
        
        // 告警线程池：1核心，2最大，队列20
        notifyExecutor = new ThreadPoolExecutor(
            1, 2, 60, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(20),
            new ThreadFactory() {
                private int count = 0;
                @Override
                public Thread newThread(Runnable r) {
                    return new Thread(r, "Notify-Worker-" + (++count));
                }
            },
            new ThreadPoolExecutor.DiscardOldestPolicy()
        );
        
        // OSS线程池：1核心，3最大，队列30
        ossExecutor = new ThreadPoolExecutor(
            1, 3, 60, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(30),
            new ThreadFactory() {
                private int count = 0;
                @Override
                public Thread newThread(Runnable r) {
                    return new Thread(r, "OSS-Worker-" + (++count));
                }
            },
            new ThreadPoolExecutor.DiscardOldestPolicy()
        );
        
        // 统计线程池：1核心，1最大，队列10（统计可以合并丢弃）
        statsExecutor = new ThreadPoolExecutor(
            1, 1, 60, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(10),
            new ThreadFactory() {
                private int count = 0;
                @Override
                public Thread newThread(Runnable r) {
                    return new Thread(r, "Stats-Worker-" + (++count));
                }
            },
            new ThreadPoolExecutor.DiscardPolicy() // 直接丢弃，统计不重要
        );
        
        log.info("BoundedExecutors初始化完成: DB={}, Notify={}, OSS={}, Stats={}",
            "2-4-50", "1-2-20", "1-3-30", "1-1-10");
    }
    
    /**
     * 提交DB任务（异步，可能被丢弃）
     */
    public void submitDb(Runnable task) {
        try {
            dbExecutor.execute(task);
        } catch (RejectedExecutionException e) {
            log.warn("DB任务被拒绝（队列满）");
        }
    }
    
    /**
     * 提交告警任务
     */
    public boolean submitNotify(Runnable task) {
        try {
            notifyExecutor.execute(task);
            return true;
        } catch (RejectedExecutionException e) {
            log.warn("告警任务被拒绝（队列满）");
            return false;
        }
    }
    
    /**
     * 提交OSS任务
     */
    public void submitOss(Runnable task) {
        try {
            ossExecutor.execute(task);
        } catch (RejectedExecutionException e) {
            log.warn("OSS任务被拒绝（队列满）");
        }
    }
    
    /**
     * 提交统计任务（最低优先级）
     */
    public void submitStats(Runnable task) {
        try {
            statsExecutor.execute(task);
        } catch (RejectedExecutionException e) {
            // 统计任务丢弃不打日志，避免刷屏
        }
    }
    
    /**
     * 获取队列状态
     */
    public String getQueueStats() {
        return String.format("DB队列=%d, 告警队列=%d, OSS队列=%d, 统计队列=%d",
            ((ThreadPoolExecutor)dbExecutor).getQueue().size(),
            ((ThreadPoolExecutor)notifyExecutor).getQueue().size(),
            ((ThreadPoolExecutor)ossExecutor).getQueue().size(),
            ((ThreadPoolExecutor)statsExecutor).getQueue().size());
    }
    
    /**
     * 关闭所有线程池
     */
    public void shutdown() {
        log.info("开始关闭BoundedExecutors...");
        dbExecutor.shutdown();
        notifyExecutor.shutdown();
        ossExecutor.shutdown();
        statsExecutor.shutdown();
        
        try {
            if (!dbExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                dbExecutor.shutdownNow();
            }
            if (!notifyExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                notifyExecutor.shutdownNow();
            }
            if (!ossExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                ossExecutor.shutdownNow();
            }
            if (!statsExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                statsExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        
        log.info("BoundedExecutors已关闭");
    }
}
