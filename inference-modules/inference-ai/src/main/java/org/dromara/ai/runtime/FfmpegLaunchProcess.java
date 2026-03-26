package org.dromara.ai.runtime;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 通过命令行启动 FFmpeg（在 Ascend 910B 环境下对应 FFmpeg-Ascend）：
 * - 解码：stdout 输出 rawvideo（BGR24，pipe:1）
 * - 推流：stdin 输入 rawvideo（BGR24，pipe:0）
 */
@Slf4j
public class FfmpegLaunchProcess implements Closeable {

    private final Process process;

    public Process getProcess() { return process; }

    @Getter
    private final InputStream stdout;

    @Getter
    private final OutputStream stdin;

    private final LinkedBlockingQueue<String> stderrLines = new LinkedBlockingQueue<>();
    private final Thread stderrThread;

    // 匹配 ffmpeg 打印的分辨率（常见格式：Video: h264 ..., 1920x1080 ...）
    private static final Pattern RES_PATTERN = Pattern.compile("Video:.*?(\\d{2,5})x(\\d{2,5})");

    public FfmpegLaunchProcess(List<String> command) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(false);
        this.process = pb.start();
        this.stdout = new BufferedInputStream(process.getInputStream(), 1 << 20);
        this.stdin = new BufferedOutputStream(process.getOutputStream(), 1 << 20);

        this.stderrThread = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.contains("Error") || line.contains("ERROR") || line.contains("Invalid") || line.contains("Failed")) {
                        log.warn("[FFMPEG] {}", line);
                    } else if (line.contains("Video:") || line.contains("Stream #")) {
                        log.debug("[FFMPEG] {}", line);
                    }
                    stderrLines.offer(line);
                }
            } catch (Exception e) {
                // ignore
            }
        });
        this.stderrThread.setDaemon(true);
        this.stderrThread.setName("FFMPEG-STDERR");
        this.stderrThread.start();
    }

    public boolean isAlive() {
        return process.isAlive();
    }

    public int waitFor(long timeoutMs) throws InterruptedException {
        boolean ok = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
        return ok ? process.exitValue() : 124;
    }

    public void destroy() {
        try { process.destroy(); } catch (Exception ignore) {}
        try {
            if (!process.waitFor(500, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
            }
        } catch (Exception ignore) {}
    }

    /** 从 stderr 里解析视频分辨率（宽高）。超时未解析到返回 null */
    public int[] waitForResolution(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try {
                String line = stderrLines.poll(50, TimeUnit.MILLISECONDS);
                if (line == null) continue;
                Matcher m = RES_PATTERN.matcher(line);
                if (m.find()) {
                    int w = Integer.parseInt(m.group(1));
                    int h = Integer.parseInt(m.group(2));
                    return new int[] {w, h};
                }
            } catch (Exception ignore) {}
        }
        return null;
    }

    @Override
    public void close() {
        destroy();
        try { stdout.close(); } catch (Exception ignore) {}
        try { stdin.close(); } catch (Exception ignore) {}
    }
}
