package org.dromara.system.util;

import cn.hutool.core.codec.Base64;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.system.domain.vo.SysOssVo;
import org.dromara.system.service.ISysOssService;

/**
 * Base64ImageToOssUtils
 *
 * @author zhanggaoxue
 * @since 2025-12-11  14:25:26
 */
public class Base64ImageToOssUtils {
    private static final ISysOssService sysOssService = SpringUtils.getBean(ISysOssService.class);

    /**
     * 上传base64图片到OSS
     *
     * @param base64Image base64图片数据（支持data:image/xxx;base64,前缀）
     * @return OSS文件ID
     */
    public static Long uploadBase64ImageToOss(String minioKey, String base64Image) {
        try {
            // 移除data:image/xxx;base64,前缀（如果存在）
            String base64Data = base64Image;
            if (base64Data.contains(",")) {
                base64Data = base64Data.substring(base64Data.indexOf(",") + 1);
            }

            // 解码base64为字节数组
            byte[] imageBytes;
            try {
                imageBytes = Base64.decode(base64Data);
            } catch (Exception e) {
                throw new ServiceException("图片数据格式错误，无法解码base64");
            }

            if (imageBytes == null || imageBytes.length == 0) {
                throw new ServiceException("图片数据为空");
            }

            // 根据base64前缀判断图片类型，默认为png
            String contentType = "image/png";
            String suffix = ".png";
            if (base64Image.startsWith("data:image/jpeg") || base64Image.startsWith("data:image/jpg")) {
                contentType = "image/jpeg";
                suffix = ".jpg";
            } else if (base64Image.startsWith("data:image/png")) {
                contentType = "image/png";
                suffix = ".png";
            } else if (base64Image.startsWith("data:image/gif")) {
                contentType = "image/gif";
                suffix = ".gif";
            } else if (base64Image.startsWith("data:image/webp")) {
                contentType = "image/webp";
                suffix = ".webp";
            }

            // 生成文件名
            String fileName = "cover_" + System.currentTimeMillis() + suffix;

            // 直接上传字节数组到OSS
            SysOssVo sysOssVo = sysOssService.uploadByteImage(minioKey, imageBytes, fileName, contentType);

            if (sysOssVo == null || sysOssVo.getOssId() == null) {
                throw new ServiceException("图片上传失败");
            }

            return sysOssVo.getOssId();
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new ServiceException("上传图片失败: " + e.getMessage());
        }
    }
}
