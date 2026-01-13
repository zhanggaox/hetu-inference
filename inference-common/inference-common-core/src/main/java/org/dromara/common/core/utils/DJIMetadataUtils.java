package org.dromara.common.core.utils;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.GpsDirectory;
import com.drew.metadata.Directory;
import com.drew.metadata.Tag;
import com.drew.lang.Rational;

import java.io.File;
import java.text.DecimalFormat;
import java.util.*;

/**
 * DJIMetadataUtils 大疆图片元数据
 *
 * @author zhanggaoxue
 * @since 2025-11-21  11:52:18
 */
public class DJIMetadataUtils {

    private static final DecimalFormat COORDINATE_FORMAT = new DecimalFormat("#.######");

    /**
     * GPS数据封装类
     */
    public static class GPSData {
        private final double latitude;
        private final double longitude;
        private final Double altitude;
        private final Date timestamp;
        private final Map<String, String> additionalInfo;

        public GPSData(double latitude, double longitude, Double altitude,
                       Date timestamp, Map<String, String> additionalInfo) {
            this.latitude = latitude;
            this.longitude = longitude;
            this.altitude = altitude;
            this.timestamp = timestamp;
            this.additionalInfo = additionalInfo != null ?
                new HashMap<>(additionalInfo) : new HashMap<>();
        }

        // Getters
        public double getLatitude() { return latitude; }
        public double getLongitude() { return longitude; }
        public Double getAltitude() { return altitude; }
        public Date getTimestamp() { return timestamp; }
        public Map<String, String> getAdditionalInfo() { return additionalInfo; }

        @Override
        public String toString() {
            return String.format("GPSData{纬度=%.6f, 经度=%.6f, 海拔=%s, 时间=%s}",
                latitude, longitude,
                altitude != null ? altitude + "m" : "未知",
                timestamp != null ? timestamp : "未知");
        }
    }

    /**
     * 从图片文件中提取GPS数据
     */
    public static GPSData extractGPSData(File imageFile) {
        try {
            Metadata metadata = ImageMetadataReader.readMetadata(imageFile);
            return extractGPSData(metadata);
        } catch (Exception e) {
            throw new RuntimeException("提取GPS数据失败: " + e.getMessage(), e);
        }
    }

    /**
     * 从图片文件路径提取GPS数据
     */
    public static GPSData extractGPSData(String imagePath) {
        return extractGPSData(new File(imagePath));
    }

    /**
     * 从Metadata对象中提取GPS数据
     */
    public static GPSData extractGPSData(Metadata metadata) {
        GpsDirectory gpsDirectory = metadata.getFirstDirectoryOfType(GpsDirectory.class);
        if (gpsDirectory == null) {
            return null;
        }

        try {
            // 提取经纬度
            double latitude = extractCoordinate(gpsDirectory, true);
            double longitude = extractCoordinate(gpsDirectory, false);

            // 提取海拔
            Double altitude = extractAltitude(gpsDirectory);

            // 提取时间戳
            Date timestamp = extractTimestamp(gpsDirectory);

            // 提取其他GPS信息
            Map<String, String> additionalInfo = extractAdditionalInfo(gpsDirectory);

            return new GPSData(latitude, longitude, altitude, timestamp, additionalInfo);

        } catch (Exception e) {
            throw new RuntimeException("解析GPS数据失败: " + e.getMessage(), e);
        }
    }

    /**
     * 提取坐标（纬度或经度）
     */
    private static double extractCoordinate(GpsDirectory gps, boolean isLatitude) {
        try {
            // 方法1: 使用getGeoLocation()获取十进制坐标（推荐）
            if (gps.getGeoLocation() != null && !gps.getGeoLocation().isZero()) {
                double coordinate = isLatitude ?
                    gps.getGeoLocation().getLatitude() :
                    gps.getGeoLocation().getLongitude();

                // 检查坐标是否有效
                if (!Double.isNaN(coordinate) && coordinate != 0.0) {
                    return Double.parseDouble(COORDINATE_FORMAT.format(coordinate));
                }
            }

            // 方法2: 手动解析度分秒格式
            return extractCoordinateFromDMS(gps, isLatitude);

        } catch (Exception e) {
            throw new RuntimeException("解析" + (isLatitude ? "纬度" : "经度") + "失败: " + e.getMessage(), e);
        }
    }

    /**
     * 从度分秒格式提取坐标
     */
    private static double extractCoordinateFromDMS(GpsDirectory gps, boolean isLatitude) {
        try {
            // 获取Rational数组（度分秒）
            Rational[] coordinates = null;
            try {
                coordinates = gps.getRationalArray(isLatitude ?
                    GpsDirectory.TAG_LATITUDE : GpsDirectory.TAG_LONGITUDE);
            } catch (Exception e) {
                // 如果getRationalArray失败，尝试从描述信息解析
                return extractCoordinateFromDescription(gps, isLatitude);
            }

            if (coordinates == null || coordinates.length < 3) {
                return extractCoordinateFromDescription(gps, isLatitude);
            }

            // 将Rational转换为double
            double degrees = coordinates[0].doubleValue();
            double minutes = coordinates[1].doubleValue();
            double seconds = coordinates[2].doubleValue();

            // 计算十进制坐标
            double decimal = degrees + (minutes / 60.0) + (seconds / 3600.0);

            // 处理方向（南北纬、东西经）
            String ref = isLatitude ?
                gps.getString(GpsDirectory.TAG_LATITUDE_REF) :
                gps.getString(GpsDirectory.TAG_LONGITUDE_REF);

            if ("S".equalsIgnoreCase(ref) || "W".equalsIgnoreCase(ref)) {
                decimal = -decimal;
            }

            return Double.parseDouble(COORDINATE_FORMAT.format(decimal));

        } catch (Exception e) {
            throw new RuntimeException("从DMS格式解析" + (isLatitude ? "纬度" : "经度") + "失败", e);
        }
    }

    /**
     * 从描述信息提取坐标（备选方法）
     */
    private static double extractCoordinateFromDescription(GpsDirectory gps, boolean isLatitude) {
        try {
            String description = gps.getDescription(isLatitude ?
                GpsDirectory.TAG_LATITUDE : GpsDirectory.TAG_LONGITUDE);

            if (description != null) {
                // 解析度分秒格式的描述，例如: "40° 44' 55.26\""
                String cleaned = description.replace("°", " ")
                    .replace("'", " ")
                    .replace("\"", "")
                    .trim();
                String[] parts = cleaned.split("\\s+");

                if (parts.length >= 3) {
                    double degrees = Double.parseDouble(parts[0]);
                    double minutes = Double.parseDouble(parts[1]);
                    double seconds = Double.parseDouble(parts[2]);

                    double decimal = degrees + (minutes / 60.0) + (seconds / 3600.0);

                    // 处理方向
                    String ref = isLatitude ?
                        gps.getString(GpsDirectory.TAG_LATITUDE_REF) :
                        gps.getString(GpsDirectory.TAG_LONGITUDE_REF);

                    if ("S".equalsIgnoreCase(ref) || "W".equalsIgnoreCase(ref)) {
                        decimal = -decimal;
                    }

                    return decimal;
                }
            }
            throw new IllegalArgumentException("无法从描述信息解析坐标");
        } catch (Exception e) {
            throw new RuntimeException("从描述信息解析坐标失败: " + e.getMessage(), e);
        }
    }

    /**
     * 提取海拔高度
     */
    private static Double extractAltitude(GpsDirectory gps) {
        try {
            // 方法1: 直接从海拔标签获取数值
            try {
                Double altitude = gps.getDoubleObject(GpsDirectory.TAG_ALTITUDE);
                if (altitude != null && !Double.isNaN(altitude)) {
                    return altitude;
                }
            } catch (Exception e) {
                // 忽略，尝试其他方法
            }

            // 方法2: 尝试获取Rational海拔值
            try {
                Rational[] altitudeRationals = gps.getRationalArray(GpsDirectory.TAG_ALTITUDE);
                if (altitudeRationals != null && altitudeRationals.length > 0) {
                    return altitudeRationals[0].doubleValue();
                }
            } catch (Exception e) {
                // 忽略，尝试其他方法
            }

            // 方法3: 从描述信息中解析
            String altitudeDesc = gps.getDescription(GpsDirectory.TAG_ALTITUDE);
            if (altitudeDesc != null) {
                // 处理常见的海拔描述格式
                if (altitudeDesc.contains(" metres")) {
                    String altStr = altitudeDesc.replace(" metres", "").trim();
                    return Double.parseDouble(altStr);
                } else if (altitudeDesc.contains(" m")) {
                    String altStr = altitudeDesc.replace(" m", "").trim();
                    return Double.parseDouble(altStr);
                } else {
                    // 尝试直接解析数字
                    try {
                        // 移除非数字字符（除了负号和小数点）
                        String numericStr = altitudeDesc.replaceAll("[^0-9.-]", "").trim();
                        if (!numericStr.isEmpty()) {
                            return Double.parseDouble(numericStr);
                        }
                    } catch (NumberFormatException e) {
                        // 忽略解析错误
                    }
                }
            }

            return null;

        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 提取时间戳
     */
    private static Date extractTimestamp(GpsDirectory gps) {
        try {
            return gps.getGpsDate();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 提取其他GPS信息
     */
    private static Map<String, String> extractAdditionalInfo(GpsDirectory gps) {
        Map<String, String> info = new LinkedHashMap<>();

        try {
            // 获取所有GPS标签
            for (Tag tag : gps.getTags()) {
                try {
                    String tagName = getTagName(tag.getTagType());
                    String description = tag.getDescription();

                    if (description != null && !description.trim().isEmpty()) {
                        info.put(tagName, description);
                    }
                } catch (Exception e) {
                    // 忽略单个标签的错误
                }
            }
        } catch (Exception e) {
            // 忽略提取额外信息时的错误
        }

        return info;
    }

    /**
     * 获取GPS标签名称
     */
    private static String getTagName(int tagType) {
        switch (tagType) {
            case GpsDirectory.TAG_VERSION_ID: return "GPS版本";
            case GpsDirectory.TAG_LATITUDE_REF: return "纬度参考";
            case GpsDirectory.TAG_LATITUDE: return "纬度";
            case GpsDirectory.TAG_LONGITUDE_REF: return "经度参考";
            case GpsDirectory.TAG_LONGITUDE: return "经度";
            case GpsDirectory.TAG_ALTITUDE_REF: return "海拔参考";
            case GpsDirectory.TAG_ALTITUDE: return "海拔";
            case GpsDirectory.TAG_TIME_STAMP: return "GPS时间";
            case GpsDirectory.TAG_SATELLITES: return "卫星数量";
            case GpsDirectory.TAG_STATUS: return "GPS状态";
            case GpsDirectory.TAG_MEASURE_MODE: return "测量模式";
            case GpsDirectory.TAG_DOP: return "精度因子";
            case GpsDirectory.TAG_SPEED_REF: return "速度参考";
            case GpsDirectory.TAG_SPEED: return "速度";
            case GpsDirectory.TAG_TRACK_REF: return "方向参考";
            case GpsDirectory.TAG_TRACK: return "方向";
            case GpsDirectory.TAG_IMG_DIRECTION_REF: return "图像方向参考";
            case GpsDirectory.TAG_IMG_DIRECTION: return "图像方向";
            case GpsDirectory.TAG_MAP_DATUM: return "地图基准";
            case GpsDirectory.TAG_DEST_LATITUDE_REF: return "目标纬度参考";
            case GpsDirectory.TAG_DEST_LATITUDE: return "目标纬度";
            case GpsDirectory.TAG_DEST_LONGITUDE_REF: return "目标经度参考";
            case GpsDirectory.TAG_DEST_LONGITUDE: return "目标经度";
            case GpsDirectory.TAG_DEST_BEARING_REF: return "目标方位参考";
            case GpsDirectory.TAG_DEST_BEARING: return "目标方位";
            case GpsDirectory.TAG_DEST_DISTANCE_REF: return "目标距离参考";
            case GpsDirectory.TAG_DEST_DISTANCE: return "目标距离";
            case GpsDirectory.TAG_PROCESSING_METHOD: return "处理方法";
            case GpsDirectory.TAG_AREA_INFORMATION: return "区域信息";
            case GpsDirectory.TAG_DATE_STAMP: return "GPS日期";
            case GpsDirectory.TAG_DIFFERENTIAL: return "差分校正";
            case GpsDirectory.TAG_H_POSITIONING_ERROR: return "水平定位误差";
            default: return "标签_" + tagType;
        }
    }

    /**
     * 批量提取多张图片的GPS数据
     */
    public static Map<String, GPSData> batchExtractGPSData(List<File> imageFiles) {
        Map<String, GPSData> results = new LinkedHashMap<>();

        for (File imageFile : imageFiles) {
            try {
                GPSData gpsData = extractGPSData(imageFile);
                results.put(imageFile.getName(), gpsData);
            } catch (Exception e) {
                System.err.println("处理文件 " + imageFile.getName() + " 时出错: " + e.getMessage());
                results.put(imageFile.getName(), null);
            }
        }

        return results;
    }

    /**
     * 检查图片是否包含GPS信息
     */
    public static boolean hasGPSData(File imageFile) {
        try {
            Metadata metadata = ImageMetadataReader.readMetadata(imageFile);
            return metadata.getFirstDirectoryOfType(GpsDirectory.class) != null;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 获取详细的元数据信息（用于调试）
     */
    public static void printAllMetadata(File imageFile) {
        try {
            Metadata metadata = ImageMetadataReader.readMetadata(imageFile);

            System.out.println("=== 图片元数据信息 ===");
            for (Directory directory : metadata.getDirectories()) {
                System.out.println("\n目录: " + directory.getName());
                for (Tag tag : directory.getTags()) {
                    System.out.println("  " + tag.getTagName() + " (" + tag.getTagType() + "): " + tag.getDescription());
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * 获取GPS目录的详细信息
     */
    public static void printGPSMetadata(File imageFile) {
        try {
            Metadata metadata = ImageMetadataReader.readMetadata(imageFile);
            GpsDirectory gpsDirectory = metadata.getFirstDirectoryOfType(GpsDirectory.class);

            if (gpsDirectory == null) {
                System.out.println("未找到GPS信息");
                return;
            }

            System.out.println("=== GPS元数据信息 ===");
            for (Tag tag : gpsDirectory.getTags()) {
                System.out.println(tag.getTagName() + " (" + tag.getTagType() + "): " + tag.getDescription());
            }

            // 显示Rational数组的原始值（用于调试）
            try {
                Rational[] latRationals = gpsDirectory.getRationalArray(GpsDirectory.TAG_LATITUDE);
                Rational[] lonRationals = gpsDirectory.getRationalArray(GpsDirectory.TAG_LONGITUDE);

                if (latRationals != null) {
                    System.out.println("\n纬度原始数据 (Rational): " + Arrays.toString(latRationals));
                }
                if (lonRationals != null) {
                    System.out.println("经度原始数据 (Rational): " + Arrays.toString(lonRationals));
                }
            } catch (Exception e) {
                // 忽略调试信息的错误
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * 简单提取经纬度（最基础的方法）
     */
    public static double[] getSimpleCoordinates(File imageFile) {
        try {
            Metadata metadata = ImageMetadataReader.readMetadata(imageFile);
            GpsDirectory gpsDirectory = metadata.getFirstDirectoryOfType(GpsDirectory.class);

            if (gpsDirectory == null) {
                return null;
            }

            if (gpsDirectory.getGeoLocation() != null && !gpsDirectory.getGeoLocation().isZero()) {
                double latitude = gpsDirectory.getGeoLocation().getLatitude();
                double longitude = gpsDirectory.getGeoLocation().getLongitude();
                return new double[]{latitude, longitude};
            }

            return null;

        } catch (Exception e) {
            return null;
        }
    }
}
