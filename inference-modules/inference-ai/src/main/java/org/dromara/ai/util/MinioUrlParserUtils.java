package org.dromara.ai.util;

import lombok.Data;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.oss.factory.OssFactory;

import java.util.regex.Pattern;

/**
 * MinioUrlParserUtils
 *
 * @author zhanggaoxue
 * @since 2025-08-19  11:49:37
 */
public class MinioUrlParserUtils {
    private static final Pattern URL_PATTERN =
            Pattern.compile("https?://[^/]+/([^/]+)/(.+)");

    public static MinioUrlInfo parse(String minioKey, String url) {
        // 使用OssClient的方法解析URL
        String baseUrl = OssFactory.instance(minioKey).getUrl();
        String relativePath = url.replace(baseUrl + StringUtils.SLASH, "");

        MinioUrlInfo info = new MinioUrlInfo();
        info.setBucketName(OssFactory.instance(minioKey).getProperties().getBucketName());
        info.setObjectName(relativePath);
        return info;
    }

    public static String buildUrl(String minioKey, String bucketName, String objectName) {
        return OssFactory.instance(minioKey).getUrl() + StringUtils.SLASH + objectName;
    }

    @Data
    public static class MinioUrlInfo {
        private String bucketName;
        private String objectName;
    }
}
