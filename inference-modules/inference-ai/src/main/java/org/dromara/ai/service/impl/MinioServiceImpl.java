package org.dromara.ai.service.impl;

import cn.hutool.core.util.IdUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.MinioStorage;
import org.dromara.ai.mapper.MinioStorageMapper;
import org.dromara.ai.service.IMinioService;
import org.dromara.common.core.utils.DateUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.core.utils.file.FileUtils;
import org.dromara.common.oss.core.OssClient;
import org.dromara.common.oss.entity.UploadResult;
import org.dromara.common.oss.factory.OssFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;

/**
 * MinioServiceImpl
 *
 * @author zhanggaoxue
 * @since 2025-08-19  10:57:54
 */
@Slf4j
@Service
public class MinioServiceImpl implements IMinioService {

    private final MinioStorageMapper storageMapper;

    @Value("${oss.temp-dir:/home/hetu/inference/service/hetu-inference/image-temp-dir}")
    private String tempDir;

    @Lazy
    public MinioServiceImpl(MinioStorageMapper storageMapper) {
        this.storageMapper = storageMapper;
    }

    /**
     * 检查并创建临时目录
     */
    private void checkAndCreateTempDir() {
        if (StringUtils.isNotEmpty(tempDir)) {
            File dir = new File(tempDir);
            if (!dir.exists()) {
                boolean created = dir.mkdirs();
                if (created) {
                    log.info("成功创建临时目录: {}", tempDir);
                } else {
                    log.error("创建临时目录失败: {}", tempDir);
                }
            }
        }
    }

    @Override
    public File downloadToTempFile(String key, String bucketName, String objectName) {
        try {
            OssClient ossClient = OssFactory.instance(key);
            // 使用OssClient下载
            Path tempFilePath = ossClient.fileDownload2(ossClient.getUrl() + StringUtils.SLASH + objectName, bucketName, objectName, tempDir);

            // 将Path转换为File
            return tempFilePath.toFile();
        } catch (Exception e) {
            throw new RuntimeException("MinIO下载失败", e);
        }
    }

    @Override
    public File downloadToTempFile(String imageUrl) {
        // 创建URL，根据imageurl下载图片存到本地tempDir路径下，返回下载后文件的全路径
        try {
            // 创建URL对象
            java.net.URL url = new java.net.URL(imageUrl);

            // 打开连接
            java.net.HttpURLConnection connection = (java.net.HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);

            // 获取输入流
            java.io.InputStream inputStream = connection.getInputStream();

            checkAndCreateTempDir();

            // 创建临时文件
            File tempFile = File.createTempFile("image-", ".jpg", new File(tempDir));

            // 将输入流写入文件
            try (java.io.FileOutputStream outputStream = new java.io.FileOutputStream(tempFile)) {
                byte[] buffer = new byte[4096];
                int bytesRead;
                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    outputStream.write(buffer, 0, bytesRead);
                }
            }

            // 关闭流
            inputStream.close();
            connection.disconnect();

            // 返回文件
            return tempFile;
        } catch (Exception e) {
            throw new RuntimeException("图片下载失败: " + e.getMessage(), e);
        }
    }

    @Override
    public File downloadToTempFile(String fileUrl, String suffix) {
        // 创建URL，根据imageurl下载图片存到本地tempDir路径下，返回下载后文件的全路径
        try {
            // 创建URL对象
            java.net.URL url = new java.net.URL(fileUrl);

            // 打开连接
            java.net.HttpURLConnection connection = (java.net.HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);

            // 获取输入流
            java.io.InputStream inputStream = connection.getInputStream();

            checkAndCreateTempDir();

            // 创建临时文件
            File tempFile = File.createTempFile("temp-", suffix, new File(tempDir));

            // 将输入流写入文件
            try (java.io.FileOutputStream outputStream = new java.io.FileOutputStream(tempFile)) {
                byte[] buffer = new byte[4096];
                int bytesRead;
                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    outputStream.write(buffer, 0, bytesRead);
                }
            }

            // 关闭流
            inputStream.close();
            connection.disconnect();

            // 返回文件
            return tempFile;
        } catch (Exception e) {
            throw new RuntimeException("文件下载失败: " + e.getMessage(), e);
        }
    }

    @Override
    public byte[] downloadToByteArray(String imageUrl) {
        try {
            // 创建 URL 对象
            java.net.URL url = new java.net.URL(imageUrl);

            // 打开连接
            java.net.HttpURLConnection connection = (java.net.HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);

            // 获取输入流
            try (java.io.InputStream inputStream = connection.getInputStream();
                 ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream()) {

                // 将输入流写入到 ByteArrayOutputStream
                byte[] buffer = new byte[4096];
                int bytesRead;
                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    byteArrayOutputStream.write(buffer, 0, bytesRead);
                }

                // 返回字节数组
                return byteArrayOutputStream.toByteArray();
            } finally {
                // 关闭连接
                connection.disconnect();
            }
        } catch (Exception e) {
            throw new RuntimeException("图片下载失败：" + e.getMessage(), e);
        }
    }

    @Override
    public MinioStorage uploadFile(String key, File file, String accessType, String cameraId, String objectName) {
        try {
            String suffix = StringUtils.substring(file.getName(), file.getName().lastIndexOf("."), file.getName().length());

            // 使用OssClient上传
            OssClient ossClient = OssFactory.instance(key);
            UploadResult result = ossClient.uploadSuffix(file, String.join("/", accessType, cameraId), suffix);
            // 保存存储记录
            return saveStorageRecord(cameraId, ossClient.getProperties().getBucketName(), result.getFilename(), FileUtils.getMimeType(suffix), file.length());
        } catch (Exception e) {
            throw new RuntimeException("MinIO上传失败", e);
        }
    }

    @Override
    public MinioStorage uploadFileNotRemove(String configKey, File file, String accessType, String cameraId, String objectName) {
        try {
            String suffix = StringUtils.substring(file.getName(), file.getName().lastIndexOf("."), file.getName().length());

            // 使用OssClient上传
            OssClient ossClient = OssFactory.instance(configKey);
            UploadResult result = ossClient.uploadSuffixNotRemove(file, String.join("/", accessType, cameraId), suffix);
            // 保存存储记录
            return saveStorageRecord(cameraId, ossClient.getProperties().getBucketName(), result.getFilename(), FileUtils.getMimeType(suffix), file.length());
        } catch (Exception e) {
            throw new RuntimeException("MinIO上传失败", e);
        }
    }

    @Override
    public MinioStorage uploadFile(String key, BufferedImage file, String accessType, String cameraId, String objectName) {
        try {
            String suffix = StringUtils.substring(objectName, objectName.lastIndexOf("."), objectName.length());

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(file, "jpg", baos);
            byte[] byteArray = baos.toByteArray();

            // 使用OssClient上传
            OssClient ossClient = OssFactory.instance(key);
            UploadResult result = ossClient.uploadSuffix2(byteArray, String.join("/", accessType, cameraId), suffix);
            // 保存存储记录
            return saveStorageRecord(cameraId, ossClient.getProperties().getBucketName(), result.getFilename(), FileUtils.getMimeType(suffix), Long.valueOf(byteArray.length));
        } catch (Exception e) {
            throw new RuntimeException("MinIO上传失败", e);
        }
    }

    @Override
    public MinioStorage uploadInputStream(String key, ByteArrayInputStream inputStream, String accessType, String cameraId, String objectName) {
        try {

            String suffix = StringUtils.substring(objectName, objectName.lastIndexOf("."), objectName.length());

            byte[] byteArray = inputStream.readAllBytes();

            // 使用OssClient上传
            OssClient ossClient = OssFactory.instance(key);
            UploadResult result = ossClient.uploadSuffix(byteArray, cameraId, suffix);
            // 保存存储记录
            return saveStorageRecord(cameraId, ossClient.getProperties().getBucketName(), result.getFilename(), FileUtils.getMimeType(suffix), Long.valueOf(byteArray.length));
        } catch (Exception e) {
            throw new RuntimeException("MinIO上传失败", e);
        }
    }

    @Override
    public String getPresignedUrl(String key, String bucketName, String objectName, Duration duration) {
        // 使用OssClient生成预签名URL
        OssClient ossClient = OssFactory.instance(key);
        return ossClient.getPrivateUrl(objectName, duration);
    }

    @Override
    public void cleanupExpiredImages(String key, String cameraId, Integer days) {
        try {
            LocalDateTime expireDate = LocalDateTime.now().minusDays(days);

            Date date = DateUtils.toDate(expireDate);

            List<MinioStorage> expiredRecords = storageMapper.selectList(Wrappers.<MinioStorage>lambdaQuery().eq(MinioStorage::getCameraId, cameraId).le(MinioStorage::getCreateTime, date));

            for (MinioStorage record : expiredRecords) {
                try {
                    // 使用OssClient删除文件
                    OssClient ossClient = OssFactory.instance(key);
                    ossClient.delete(ossClient.getUrl() + StringUtils.SLASH + record.getObjectName());
                    storageMapper.deleteById(record);
                    log.info("清理过期文件: {}", record.getObjectName());
                } catch (Exception e) {
                    log.error("删除文件失败: {}", record.getObjectName(), e);
                }
            }
        } catch (Exception e) {
            log.error("清理过期图片异常", e);
        }
    }

    private String generateObjectName(String prefix, String fileName) {
        String extension = fileName.substring(fileName.lastIndexOf('.'));
        return prefix + "/" + IdUtil.fastSimpleUUID() + extension;
    }

    private MinioStorage saveStorageRecord(String cameraId, String bucketName, String objectName, String contentType, Long fileSize) {
        MinioStorage storage = new MinioStorage();
        storage.setCameraId(cameraId);
        storage.setBucketName(bucketName);
        storage.setObjectName(objectName);
        storage.setContentType(contentType);
        storage.setFileSize(fileSize);
        storage.setStorageClass("STANDARD");
        storage.setProcessed(false);
        storage.setCreateTime(DateUtils.getNowDate());
        storage.setUpdateTime(DateUtils.getNowDate());

        storageMapper.insert(storage);
        return storage;
    }
}
