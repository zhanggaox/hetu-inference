package org.dromara.ai.runtime;

import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 运行环境探测：自动在 JavaCV FFmpeg 与 Ascend FFmpeg-Ascend CLI 之间切换。
 *
 * 规则（从高到低）：
 * 1) 显式配置 algorithm.video.backend=javacv|ffmpeg|ascend-cli|ascend|npu|910b
 * 2) auto：若检测到 Ascend 运行环境 且 检测到可用的 FFmpeg-Ascend（可执行），选择 FFMPEG_ASCEND_CLI
 * 3) 其它情况：回退 FFMPEG_JAVACV
 */
@Slf4j
public final class VideoBackendDetector {

    private VideoBackendDetector() {}

    public static VideoBackend detect(String prefer, String ffmpegAscendBin) {
        String p = (prefer == null) ? "auto" : prefer.trim().toLowerCase();
        String bin = (ffmpegAscendBin == null || ffmpegAscendBin.isBlank()) ? "ffmpeg" : ffmpegAscendBin.trim();

        if ("ffmpeg".equals(p) || "javacv".equals(p)) {
            return VideoBackend.FFMPEG_JAVACV;
        }
        if ("ascend".equals(p) || "ascend-cli".equals(p) || "npu".equals(p) || "910b".equals(p)) {
            return (isAscendPresent() && isFfmpegAscendAvailable(bin))
                ? VideoBackend.FFMPEG_ASCEND_CLI
                : VideoBackend.FFMPEG_JAVACV;
        }

        // auto
        if (isAscendPresent() && isFfmpegAscendAvailable(bin)) {
            return VideoBackend.FFMPEG_ASCEND_CLI;
        }
        return VideoBackend.FFMPEG_JAVACV;
    }

    /** 是否存在 Ascend 运行环境（粗略探测） */
    public static boolean isAscendPresent() {
        try {
            if (Files.exists(Path.of("/usr/local/Ascend")) || Files.exists(Path.of("/usr/local/Ascend/ascend-toolkit"))) {
                return true;
            }
            // 典型设备节点（不同版本可能不同）
            if (Files.exists(Path.of("/dev/davinci0")) || Files.exists(Path.of("/dev/davinci_manager")) || Files.exists(Path.of("/dev/hisi_hdc"))) {
                return true;
            }
            // npu-smi
            return commandExists("npu-smi");
        } catch (Exception e) {
            return false;
        }
    }

    /** FFmpeg-Ascend 是否可用（只检查可执行文件存在/可运行，不强依赖 decoder 列表） */
    public static boolean isFfmpegAscendAvailable(String ffmpegBin) {
        if (ffmpegBin == null || ffmpegBin.isBlank()) return false;

        // 1) PATH 可执行
        if (commandExists(ffmpegBin)) {
            return true;
        }

        // 2) 绝对路径
        return new File(ffmpegBin).exists();
    }

    public static boolean commandExists(String cmd) {
        if (cmd == null || cmd.isBlank()) return false;

        // PATH查询
        int code = runCommand(List.of("bash", "-lc", "command -v " + cmd + " >/dev/null 2>&1"), 1500);
        if (code == 0) return true;

        // 常见位置
        String[] candidates = new String[] {"/usr/bin/" + cmd, "/usr/local/bin/" + cmd, "/bin/" + cmd};
        for (String p : candidates) {
            if (new File(p).exists()) return true;
        }
        return false;
    }

    private static int runCommand(List<String> cmd, long timeoutMs) {
        try {
            ProcessBuilder pb = new ProcessBuilder(new ArrayList<>(cmd));
            pb.redirectErrorStream(true);
            Process p = pb.start();
            boolean ok = p.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
            if (!ok) {
                p.destroyForcibly();
                return 124;
            }
            return p.exitValue();
        } catch (Exception e) {
            return 127;
        }
    }
}
