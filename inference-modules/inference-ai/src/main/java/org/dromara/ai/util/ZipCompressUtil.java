package org.dromara.ai.util;

import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.oss.constant.InferenceConstant;
import org.dromara.common.oss.core.OssClient;
import org.dromara.common.oss.factory.OssFactory;


import java.io.*;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * ZIP压缩工具类
 * 提供通用的ZIP压缩功能，支持从OSS获取文件并压缩到ZIP
 *
 * @author gssong
 */
@Slf4j
public class ZipCompressUtil {

    /**
     * 将多个图片文件打包成ZIP并直接通过HttpServletResponse输出
     * @param imagePaths 图片文件路径列表
     * @param response HttpServletResponse对象
     * @throws IOException
     */
    public static void zipImagesToResponse(List<String> imagePaths,
                                           HttpServletResponse response)  {

        // 设置响应头
        response.setContentType("application/zip");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Content-Disposition",
            "attachment; filename=\"" + encodeFileName(UUID.randomUUID().toString()) + "\"");
        OssClient ossClient = OssFactory.instance(InferenceConstant.IMAGE_MINIO_KEY);
        // 创建ZIP输出流，直接输出到response
        try (ZipOutputStream zos = new ZipOutputStream(response.getOutputStream())) {
            byte[] buffer = new byte[8192]; // 8KB缓冲区

            int successCount = 0;
//            int totalCount = imagePaths.size();


            for (String imagePath : imagePaths) {

//                // 获取文件名，处理重名问题
                String entryName = imagePath.split("/")[imagePath.split("/").length - 1];

                try (InputStream fis = ossClient.getObjectContent(imagePath)) {
                    // 创建ZIP条目
                    ZipEntry zipEntry = new ZipEntry(entryName);
                    zos.putNextEntry(zipEntry);

                    // 将文件内容写入ZIP
                    int length;
                    while ((length = fis.read(buffer)) > 0) {
                        zos.write(buffer, 0, length);
                    }

                    zos.closeEntry();
//                    successCount++;


                } catch (IOException e) {
                    System.err.println("处理文件失败: " + imagePath + " - " + e.getMessage());

                }
            }

        } catch (Exception e) {
            log.error("压缩文件失败：{}",e.getMessage(),e);

        }
    }

    /**
     * 获取唯一的条目名称，避免重名
     */
    private static String getUniqueEntryName(String fileName, int count) {
//        String fileName = file.getName();
        String baseName = fileName.contains(".") ?
            fileName.substring(0, fileName.lastIndexOf('.')) : fileName;
        String extension = fileName.contains(".") ?
            fileName.substring(fileName.lastIndexOf('.')) : "";

        // 如果这是第一个文件，使用原始文件名
        if (count == 0) {
            return fileName;
        }

        // 否则添加序号
        return baseName + "_" + count + extension;
    }

    /**
     * 对文件名进行URL编码，确保浏览器正确下载
     */
    private static String encodeFileName(String fileName) {
        try {
            // 确保文件名以.zip结尾
            if (!fileName.toLowerCase().endsWith(".zip")) {
                fileName += ".zip";
            }

            // 使用URLEncoder编码，但需要处理空格
            return java.net.URLEncoder.encode(fileName, "UTF-8")
                .replaceAll("\\+", "%20");
        } catch (UnsupportedEncodingException e) {
            return "images.zip";
        }
    }
}
