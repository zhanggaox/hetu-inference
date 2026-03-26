package org.dromara.ai.runtime;

/**
 * 视频IO后端选择：
 * - FFMPEG_JAVACV：原 JavaCV FFmpegFrameGrabber/Recorder（Windows/CPU/NVIDIA 默认）
 * - FFMPEG_ASCEND_CLI：Ascend 910B 环境使用 FFmpeg-Ascend（命令行进程，stdout/stdin 管道）
 */
public enum VideoBackend {
    FFMPEG_JAVACV,
    FFMPEG_ASCEND_CLI
}
