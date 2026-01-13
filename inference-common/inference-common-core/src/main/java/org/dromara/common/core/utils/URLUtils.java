package org.dromara.common.core.utils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * URLUtils
 *
 * @author zhanggaoxue
 * @since 2025-11-21  12:01:30
 */
public class URLUtils {

    /**
     * 将URL中的IP和端口替换为指定的主机地址
     * @param url 原始URL
     * @param targetHost 目标主机地址（格式：ip:port 或 domain:port）
     * @return 替换后的URL
     */
    public static String replaceWithHost(String url, String targetHost) {
        if (url == null || url.trim().isEmpty() || targetHost == null || targetHost.trim().isEmpty()) {
            return url;
        }

        try {
            // 如果URL包含协议头
            if (url.startsWith("http://") || url.startsWith("https://")) {
                java.net.URL urlObj = new java.net.URL(url);
                String protocol = urlObj.getProtocol();
                String path = urlObj.getPath();

                // 构建新的URL：protocol://targetHost/path
                return protocol + "://" + targetHost + path;
            }

            // 如果没有协议头，使用正则表达式替换IP:端口
            String pattern = "\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}:\\d+";
            java.util.regex.Pattern ipPortPattern = java.util.regex.Pattern.compile(pattern);
            java.util.regex.Matcher matcher = ipPortPattern.matcher(url);

            if (matcher.find()) {
                // 替换找到的IP:端口为targetHost
                return matcher.replaceFirst(targetHost);
            }

            // 如果没有找到IP:端口模式，尝试在适当位置插入targetHost
            return insertHost(url, targetHost);

        } catch (Exception e) {
            // 如果解析失败，使用字符串处理方法
            return replaceWithHostByString(url, targetHost);
        }
    }

    /**
     * 使用字符串操作替换IP和端口（备选方法）
     */
    private static String replaceWithHostByString(String url, String targetHost) {
        if (url == null || url.trim().isEmpty()) {
            return url;
        }

        // 查找 "//" 的位置
        int protocolIndex = url.indexOf("//");
        if (protocolIndex != -1) {
            // 找到协议部分
            String protocol = url.substring(0, protocolIndex + 2);
            String remaining = url.substring(protocolIndex + 2);

            // 找到路径开始的位置（第一个斜杠）
            int pathStart = remaining.indexOf("/");
            if (pathStart != -1) {
                String path = remaining.substring(pathStart);
                return protocol + targetHost + path;
            } else {
                // 如果没有路径，只保留协议和targetHost
                return protocol + targetHost;
            }
        }

        // 如果没有协议头，直接查找IP:端口格式
        String pattern = "\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}:\\d+";
        java.util.regex.Pattern ipPortPattern = java.util.regex.Pattern.compile(pattern);
        java.util.regex.Matcher matcher = ipPortPattern.matcher(url);

        if (matcher.find()) {
            return matcher.replaceFirst(targetHost);
        }

        return url;
    }

    /**
     * 在URL中插入主机地址（当URL中没有明确的IP:端口时使用）
     */
    private static String insertHost(String url, String targetHost) {
        if (url == null) {
            return null;
        }

        // 如果URL以协议开头，在协议后插入targetHost
        if (url.startsWith("http://")) {
            return "http://" + targetHost + url.substring(7); // 7是 "http://" 的长度
        } else if (url.startsWith("https://")) {
            return "https://" + targetHost + url.substring(8); // 8是 "https://" 的长度
        }

        // 如果URL以斜杠开头，添加协议和targetHost
        if (url.startsWith("/")) {
            return "http://" + targetHost + url;
        }

        // 其他情况返回原URL
        return url;
    }

    /**
     * 批量替换URL列表中的主机地址
     * @param urls URL列表
     * @param targetHost 目标主机地址
     * @return 替换后的URL列表
     */
    public static List<String> batchReplaceWithHost(List<String> urls, String targetHost) {
        if (urls == null || targetHost == null) {
            return urls;
        }

        List<String> result = new ArrayList<>();
        for (String url : urls) {
            result.add(replaceWithHost(url, targetHost));
        }
        return result;
    }

    /**
     * 替换URL中的主机地址（支持多种主机配置）
     * @param url 原始URL
     * @param hostConfig 主机配置映射（key: 原主机, value: 目标主机）
     * @return 替换后的URL
     */
    public static String replaceWithHostConfig(String url, Map<String, String> hostConfig) {
        if (url == null || hostConfig == null || hostConfig.isEmpty()) {
            return url;
        }

        try {
            java.net.URL urlObj = new java.net.URL(url);
            String protocol = urlObj.getProtocol();
            String host = urlObj.getHost();
            int port = urlObj.getPort();
            String path = urlObj.getPath();

            // 构建原主机标识（host:port 或 host）
            String originalHost = (port != -1) ? host + ":" + port : host;

            // 查找匹配的目标主机
            for (Map.Entry<String, String> entry : hostConfig.entrySet()) {
                if (originalHost.equals(entry.getKey()) || host.equals(entry.getKey())) {
                    return protocol + "://" + entry.getValue() + path;
                }
            }

            // 如果没有匹配的配置，返回原URL
            return url;

        } catch (Exception e) {
            // 如果解析失败，使用字符串匹配
            return replaceWithHostConfigByString(url, hostConfig);
        }
    }

    /**
     * 使用字符串操作替换主机配置
     */
    private static String replaceWithHostConfigByString(String url, Map<String, String> hostConfig) {
        if (url == null || hostConfig == null) {
            return url;
        }

        for (Map.Entry<String, String> entry : hostConfig.entrySet()) {
            String originalHost = entry.getKey();
            String targetHost = entry.getValue();

            // 尝试匹配并替换
            if (url.contains(originalHost)) {
                return url.replace(originalHost, targetHost);
            }
        }

        return url;
    }

    /**
     * 将URL中的IP和端口替换为冒号，保留协议头和路径
     * @param url 原始URL
     * @return 替换后的URL（格式：http://:/path 或 http:// : /path）
     */
    public static String replaceHostWithColon(String url) {
        if (url == null || url.trim().isEmpty()) {
            return url;
        }

        try {
            // 如果URL包含协议头
            if (url.startsWith("http://") || url.startsWith("https://")) {
                java.net.URL urlObj = new java.net.URL(url);
                String protocol = urlObj.getProtocol();
                String path = urlObj.getPath();

                // 返回格式：http://:/path
                return protocol + "://:" + path;
            }

            // 如果没有协议头，但包含IP:端口格式
            String pattern = "\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}:\\d+";
            java.util.regex.Pattern ipPortPattern = java.util.regex.Pattern.compile(pattern);
            java.util.regex.Matcher matcher = ipPortPattern.matcher(url);

            if (matcher.find()) {
                String ipPort = matcher.group();
                // 替换IP:端口为 :
                return url.replace(ipPort, ":");
            }

            return url;

        } catch (Exception e) {
            return replaceHostWithColonByString(url);
        }
    }

    /**
     * 使用字符串操作替换主机为冒号
     */
    private static String replaceHostWithColonByString(String url) {
        if (url == null || url.trim().isEmpty()) {
            return url;
        }

        // 查找 "//" 的位置
        int protocolIndex = url.indexOf("//");
        if (protocolIndex != -1) {
            String protocol = url.substring(0, protocolIndex + 2);
            String remaining = url.substring(protocolIndex + 2);

            int pathStart = remaining.indexOf("/");
            if (pathStart != -1) {
                String path = remaining.substring(pathStart);
                return protocol + ":" + path;
            }
        }

        return url;
    }

    /**
     * 替换为带空格的格式：http:// : /path
     */
    public static String replaceHostWithSpacedColon(String url) {
        if (url == null || url.trim().isEmpty()) {
            return url;
        }

        try {
            if (url.startsWith("http://") || url.startsWith("https://")) {
                java.net.URL urlObj = new java.net.URL(url);
                String protocol = urlObj.getProtocol();
                String path = urlObj.getPath();

                return protocol + ":// :" + path;
            }

            String pattern = "\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}:\\d+";
            java.util.regex.Pattern ipPortPattern = java.util.regex.Pattern.compile(pattern);
            java.util.regex.Matcher matcher = ipPortPattern.matcher(url);

            if (matcher.find()) {
                return url.replace(matcher.group(), " :");
            }

            return url;

        } catch (Exception e) {
            return replaceHostWithSpacedColonByString(url);
        }
    }

    /**
     * 使用字符串操作替换为带空格的格式
     */
    private static String replaceHostWithSpacedColonByString(String url) {
        if (url == null || url.trim().isEmpty()) {
            return url;
        }

        int protocolIndex = url.indexOf("//");
        if (protocolIndex != -1) {
            String protocol = url.substring(0, protocolIndex + 2);
            String remaining = url.substring(protocolIndex + 2);

            int pathStart = remaining.indexOf("/");
            if (pathStart != -1) {
                String path = remaining.substring(pathStart);
                return protocol + " :" + path;
            }
        }

        return url;
    }

    /**
     * 提取URL中的路径部分（去除协议和主机）
     */
    public static String extractPath(String url) {
        if (url == null) {
            return null;
        }

        try {
            java.net.URL urlObj = new java.net.URL(url);
            return urlObj.getPath();
        } catch (Exception e) {
            int protocolIndex = url.indexOf("//");
            if (protocolIndex != -1) {
                String remaining = url.substring(protocolIndex + 2);
                int pathStart = remaining.indexOf("/");
                if (pathStart != -1) {
                    return remaining.substring(pathStart);
                }
            }
            return url;
        }
    }

    /**
     * 获取URL中的主机部分
     */
    public static String getHost(String url) {
        if (url == null) {
            return null;
        }

        try {
            java.net.URL urlObj = new java.net.URL(url);
            if (urlObj.getPort() != -1) {
                return urlObj.getHost() + ":" + urlObj.getPort();
            }
            return urlObj.getHost();
        } catch (Exception e) {
            return null;
        }
    }
}
