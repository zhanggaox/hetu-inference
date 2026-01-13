package org.dromara.common.m7s.service.impl;

import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.encrypt.utils.EncryptUtils;
import org.dromara.common.m7s.config.M7sProperties;
import org.dromara.common.m7s.dto.PlayStreamInfo;
import org.dromara.common.m7s.dto.StreamInfoResponse;
import org.dromara.common.m7s.dto.StreamListResponse;
import org.dromara.common.m7s.service.M7sStreamService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * M7sStreamServiceImpl
 *
 * @author zhanggaoxue
 * @since 2025-10-14  16:02:48
 */
@Service
public class M7sStreamServiceImpl implements M7sStreamService {

    @Autowired
    private M7sHttpClient apiClient;

    @Autowired
    private M7sProperties m7sProperties;

    @Override
    public String getPushStreamUrl(String channel) {
        // 添加直播前缀
        channel = m7sProperties.getLivePrefix() + channel;
        String futureHexTimestamp = this.getFutureHexTimestamp();
        String token = EncryptUtils.encryptByMd5(m7sProperties.getSecretKey() + channel + futureHexTimestamp);
        return getLivePrefix("rtmp", false) + channel + "?secret=" + token + "&expire=" + futureHexTimestamp;
    }

    @Override
    public List<PlayStreamInfo> getPlayStreamUrlList(String channel) {
        List<PlayStreamInfo> playList = new ArrayList<>();
        channel = m7sProperties.getLivePrefix() + channel;
//        String futureHexTimestamp = this.getFutureHexTimestamp();
//        String token = EncryptUtils.encryptByMd5(m7sProperties.getSecretKey() + channel + futureHexTimestamp);
//        playList.add(new PlayStreamInfo("rtmp", getLivePrefix("rtmp", true) + channel + "?secret=" + token + "&expire=" + futureHexTimestamp));
//        playList.add(new PlayStreamInfo("http-flv", getLivePrefix("httpflv", true) + channel + "?secret=" + token + "&expire=" + futureHexTimestamp));
//        playList.add(new PlayStreamInfo("http-mp4", getLivePrefix("httpmp4", true) + channel + "?secret=" + token + "&expire=" + futureHexTimestamp));
//        return playList;

        playList.add(new PlayStreamInfo("RTMP", getLivePrefix("rtmp", true) + channel));
        playList.add(new PlayStreamInfo("HTTP-FLV", getLivePrefix("httpflv", true) + channel+".flv"));
        return playList;
    }

    /**
     * 获取当前所在小时的整点时间戳（秒级），加上12小时后的时间戳，并转换为16进制字符串。
     *
     * @return 返回带有前导零的16进制时间戳字符串
     */
    private String getFutureHexTimestamp() {
        LocalDateTime now = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0);
        long currentTimeInSeconds = now.atZone(ZoneId.systemDefault()).toEpochSecond();
        long twelveHoursInSeconds = 12 * 60 * 60;
        long futureTimeInSeconds = currentTimeInSeconds + twelveHoursInSeconds;
        return String.format("%08x", futureTimeInSeconds).toUpperCase();
    }

    @Override
    public StreamListResponse getStreamList() {
        String response = apiClient.get("/api/stream/list");
        return apiClient.parseResponse(response, StreamListResponse.class);
    }

    @Override
    public StreamInfoResponse getStreamInfo(String streamPath) {
        String response = apiClient.get("/api/stream/info/" + streamPath);
        return apiClient.parseResponse(response, StreamInfoResponse.class);
    }

    @Override
    public boolean stopStream(String streamPath) {
        String response = apiClient.post("/api/stream/stop/" + streamPath, "");
        return handleResponse(response);
    }

    @Override
    public boolean pauseStream(String streamPath) {
        String response = apiClient.post("/api/stream/pause/" + streamPath, "");
        return handleResponse(response);
    }

    @Override
    public boolean resumeStream(String streamPath) {
        String response = apiClient.post("/api/stream/resume/" + streamPath, "");
        return handleResponse(response);
    }

    @Override
    public boolean seekStream(String streamPath, long timeStamp) {
        String body = String.format("{\"timeStamp\":%d}", timeStamp);
        String response = apiClient.post("/api/stream/seek/" + streamPath, body);
        return handleResponse(response);
    }

    @Override
    public boolean setSpeed(String streamPath, double speed) {
        String body = String.format("{\"speed\":%f}", speed);
        String response = apiClient.post("/api/stream/speed/" + streamPath, body);
        return handleResponse(response);
    }

    private boolean handleResponse(String response) {
        // todo 临时处理，实际应解析json
        return response != null && !response.isEmpty();
    }

    @Override
    public String getLivePrefix(String type, boolean isPublic) {
        switch (type) {
            case "rtmp":
                return isPublic && StringUtils.isNotBlank(m7sProperties.getPublicIp())
                    ? m7sProperties.getRtmpPrefix() + m7sProperties.getPublicIp() + ":" + m7sProperties.getRtmpPort() + "/"
                    : m7sProperties.getRtmpPrefix() + m7sProperties.getIp() + ":" + m7sProperties.getRtmpPort() + "/";
            case "httpflv":
                return isPublic && StringUtils.isNotBlank(m7sProperties.getPublicIp())
                    ? m7sProperties.getHttpPrefix() + m7sProperties.getPublicIp() + ":" + m7sProperties.getPublicHttpPort() + m7sProperties.getHttpFlvPrefix()
                    : m7sProperties.getHttpPrefix() + m7sProperties.getIp() + ":" + m7sProperties.getHttpPort() + m7sProperties.getHttpFlvPrefix();
            case "inhttpflv":
                return isPublic && StringUtils.isNotBlank(m7sProperties.getPublicIp())
                    ? m7sProperties.getHttpPrefix() + m7sProperties.getPublicIp() + ":" + m7sProperties.getPublicHttpPort() + m7sProperties.getHttpFlvPrefix()
                    : m7sProperties.getHttpPrefix() + m7sProperties.getIp() + ":" + m7sProperties.getHttpPort() + m7sProperties.getHttpFlvPrefix();
            case "wsflv":
                return isPublic && StringUtils.isNotBlank(m7sProperties.getPublicIp())
                    ? m7sProperties.getWsPrefix() + m7sProperties.getPublicIp() + ":" + m7sProperties.getPublicHttpPort() + m7sProperties.getWsFlvPrefix()
                    : m7sProperties.getWsPrefix() + m7sProperties.getIp() + ":" + m7sProperties.getHttpPort() + m7sProperties.getWsFlvPrefix();
            case "inwsflv":
                return isPublic && StringUtils.isNotBlank(m7sProperties.getPublicIp())
                    ? m7sProperties.getWsPrefix() + m7sProperties.getPublicIp() + ":" + m7sProperties.getPublicHttpPort() + m7sProperties.getWsFlvPrefix()
                    : m7sProperties.getWsPrefix() + m7sProperties.getIp() + ":" + m7sProperties.getHttpPort() + m7sProperties.getWsFlvPrefix();
            case "httsflv":
                return m7sProperties.getHttpsPrefix() + m7sProperties.getDomain() + ":" + m7sProperties.getSslPort() + m7sProperties.getHttpsFlvPrefix();
            case "http":
                return isPublic && StringUtils.isNotBlank(m7sProperties.getPublicIp())
                    ? m7sProperties.getHttpPrefix() + m7sProperties.getPublicIp() + ":" + m7sProperties.getPublicHttpPort()
                    : m7sProperties.getHttpPrefix() + m7sProperties.getIp() + ":" + m7sProperties.getHttpPort();
            case "https":
                return m7sProperties.getHttpsPrefix() + m7sProperties.getDomain() + ":" + m7sProperties.getSslPort();
            case "wssflv":
                return m7sProperties.getWssPrefix() + m7sProperties.getDomain() + ":" + m7sProperties.getSslPort() + m7sProperties.getWssFlvPrefix();
            case "wsvideo":
                return isPublic && StringUtils.isNotBlank(m7sProperties.getPublicIp())
                    ? m7sProperties.getWsPrefix() + m7sProperties.getPublicIp() + ":" + m7sProperties.getPublicHttpPort() + m7sProperties.getVideoFlvPrefix()
                    : m7sProperties.getWsPrefix() + m7sProperties.getIp() + ":" + m7sProperties.getHttpPort() + m7sProperties.getVideoFlvPrefix();
            case "wssvideo":
                return m7sProperties.getWssPrefix() + m7sProperties.getDomain() + ":" + m7sProperties.getSslPort() + m7sProperties.getVideoFlvPrefix();
            case "httpmp4":
                return m7sProperties.getHttpPrefix() + m7sProperties.getDomain() + ":" + m7sProperties.getHttpPort() + m7sProperties.getHttpMp4Prefix();
            default:
                return "";
        }
    }
}
