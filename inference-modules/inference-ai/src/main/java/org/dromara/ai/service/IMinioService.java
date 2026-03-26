package org.dromara.ai.service;


import org.dromara.ai.domain.MinioStorage;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.time.Duration;

/**
 * IMinioService
 *
 * @author zhanggaoxue
 * @since 2025-08-19  10:56:45
 */
public interface IMinioService {

    /**
     * 下载图片到本地临时文件
     */
    File downloadToTempFile(String configKey, String bucketName, String objectName);

    /**
     * 下载图片到本地临时文件
     */
    File downloadToTempFile(String imageUrl);

    /**
     * 下载文件到本地临时文件
     * @param fileUrl 文件URL
     * @param suffix 文件后缀名
     * @return
     */
    File downloadToTempFile(String fileUrl, String suffix);

    /**
     * 下载图片到字节数组
     */
    byte[] downloadToByteArray(String imageUrl);

    /**
     * 上传本地文件到MinIO
     */
    MinioStorage uploadFile(String configKey, File file, String accessType, String cameraId, String objectName);

    /**
     * 上传图片帧到MinIO,不删除本地文件
     */
    MinioStorage uploadFileNotRemove(String configKey, File file, String accessType, String cameraId, String objectName);

    /**
     * 上传图片帧到MinIO
     */
    MinioStorage uploadFile(String configKey, BufferedImage file, String accessType, String cameraId, String objectName);

    MinioStorage uploadInputStream(String configKey, ByteArrayInputStream inputStream, String accessType, String cameraId, String objectName);

    /**
     * 获取图片的临时下载URL
     */
    String getPresignedUrl(String configKey, String bucketName, String objectName, Duration duration);

    /**
     * 清理过期图片
     */
    void cleanupExpiredImages(String key, String cameraId, Integer days);
}
