package org.dromara.ai.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.VideoTaskLog;
import org.dromara.ai.domain.WrongImage;
import org.dromara.ai.domain.bo.PushWrongImageBo;
import org.dromara.ai.domain.bo.WrongImageBo;
import org.dromara.ai.domain.bo.WrongImageListBo;
import org.dromara.ai.domain.vo.WrongImageVo;
import org.dromara.ai.enumeration.SampleType;
import org.dromara.ai.mapper.SceneMapper;
import org.dromara.ai.mapper.WrongImageMapper;
import org.dromara.ai.service.IImageProcessingTaskService;
import org.dromara.ai.service.IMinioService;
import org.dromara.ai.service.IVideoTaskLogService;
import org.dromara.ai.service.IWrongImageService;
import org.dromara.ai.util.ZipCompressUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.oss.constant.InferenceConstant;
import org.dromara.system.domain.vo.SysOssVo;
import org.dromara.system.service.ISysOssService;
import org.dromara.system.util.Base64ImageToOssUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * WrongImageServiceImpl
 *
 * @author zhanggaoxue
 * @since 2025-12-11  11:07:12
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IWrongImageServiceImpl implements IWrongImageService {
    private final WrongImageMapper baseMapper;
    private final SceneMapper sceneMapper;
    private final IImageProcessingTaskService imageProcessingTaskService;
    private final IVideoTaskLogService videoTaskLogService;
    private final IMinioService minioService;
    private final ISysOssService sysOssService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void pushImage(PushWrongImageBo bo) {
        try {
            WrongImage wrongImage = new WrongImage();

            // 所属场景ID列表，String转为Long
            wrongImage.setSceneIdList(bo.getSceneIdList().stream().map(Long::parseLong).distinct().collect(Collectors.toList()));
            // 根据场景列表获取版本Id列表
            List<Long> modelVersionIds = new ArrayList<>();
            bo.getSceneIdList().forEach(sceneId -> {
                // 根据场景ID获取模型版本ID列表
                modelVersionIds.addAll(sceneMapper.getModelVersionIdListBySceneId(Long.parseLong(sceneId)));
            });

            wrongImage.setModelVersionIdList(modelVersionIds.stream().distinct().collect(Collectors.toList()));

            if (modelVersionIds.isEmpty()) {
                log.debug("模型版本ID列表为空，不上传图片");
                return;
            }

            if (StringUtils.isNotBlank(bo.getCallBackId())) {

                ImageProcessingTask imageTask = imageProcessingTaskService.getTaskById(Long.parseLong(bo.getCallBackId()));
                VideoTaskLog videoTaskLog = videoTaskLogService.getLogInfo(Long.parseLong(bo.getCallBackId()));

                // 获取图片本地路径
                String imageUrl = Optional.ofNullable(videoTaskLog).map(VideoTaskLog::getOriginalImageUrl).orElse(
                    Optional.ofNullable(imageTask).map(ImageProcessingTask::getLocalImageUrl).orElse(null)
                );

                if (imageUrl != null) {
                    String fileName = imageUrl.substring(imageUrl.lastIndexOf("/") + 1);

                    byte[] fileBytes = minioService.downloadToByteArray(imageUrl);

                    try {
                        // 上传图片到Minio获取图片URL
                        SysOssVo sysOssVo = sysOssService.uploadByteImage(
                            InferenceConstant.IMAGE_MINIO_KEY,
                            fileBytes,
                            fileName,
                            getContentTypeByFileName(fileName)
                        );

                        wrongImage.setImageOssId(sysOssVo.getOssId());
                        // 图片名称
                        wrongImage.setImageName(bo.getImageName());
                        // 样本类型
                        wrongImage.setSampleType(bo.getSampleType() == null ? SampleType.NEGATIVE : bo.getSampleType());

                        baseMapper.insert(wrongImage);
                    } finally {
                        fileBytes = null;
                    }
                }
            } else if (StringUtils.isNotBlank(bo.getImageBase64())) {
                // 上传图片到Minio获取图片URL
                Long ossId = Base64ImageToOssUtils.uploadBase64ImageToOss(
                    InferenceConstant.IMAGE_MINIO_KEY,
                    bo.getImageBase64()
                );

                wrongImage.setImageOssId(ossId);

                // 图片名称
                wrongImage.setImageName(bo.getImageName());

                baseMapper.insert(wrongImage);
            }

        } catch (Exception e) {
            log.error("推送错误图片失败", e);
            e.printStackTrace();
        }
    }

    @Override
    public TableDataInfo<WrongImageVo> list(WrongImageListBo wrongImageListBo, PageQuery pageQuery) {
        Page<WrongImageVo> page = new Page<>(pageQuery.getPageNum(), pageQuery.getPageSize());
        Page<WrongImageVo> pageInfo = baseMapper.listPage(wrongImageListBo, page);
        return TableDataInfo.build(pageInfo);
    }

    @Override
    public void del(Long wrongImageId) {
        baseMapper.deleteById(wrongImageId);
    }

    @Override
    public void edit(WrongImageBo wrongImageBo) {
        if (wrongImageBo.getWrongImageId() == null) {
            throw new ServiceException("图片ID不能为null");
        }
        baseMapper.updateById(wrongImageBo);
    }

    @Override
    public void downToZip(WrongImageListBo wrongImageListBo, HttpServletResponse response) {
        List<WrongImageVo> list = baseMapper.list(wrongImageListBo);
        if (CollectionUtil.isNotEmpty(list)) {
            List<String> imagesList = list.stream().map(WrongImageVo::getImageUrl).toList();
            ZipCompressUtil.zipImagesToResponse(imagesList, response);
        }
    }

    /**
     * 根据文件名获取 Content-Type
     *
     * @param fileName 文件名（包含后缀）
     * @return MIME 类型，如 "image/jpeg"、"image/png" 等
     */
    private String getContentTypeByFileName(String fileName) {
        if (fileName == null || fileName.isEmpty()) {
            return "application/octet-stream";
        }

        int lastDotIndex = fileName.lastIndexOf(".");
        if (lastDotIndex == -1 || lastDotIndex == fileName.length() - 1) {
            return "application/octet-stream";
        }

        String suffix = fileName.substring(lastDotIndex + 1).toLowerCase();
        return switch (suffix) {
            case "jpg", "jpeg" -> "image/jpeg";
            case "png" -> "image/png";
            case "gif" -> "image/gif";
            case "bmp" -> "image/bmp";
            case "webp" -> "image/webp";
            case "svg" -> "image/svg+xml";
            case "ico" -> "image/x-icon";
            case "tiff", "tif" -> "image/tiff";
            case "heic" -> "image/heic";
            case "heif" -> "image/heif";
            default -> "application/octet-stream";
        };
    }
}
