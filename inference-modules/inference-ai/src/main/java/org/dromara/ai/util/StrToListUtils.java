package org.dromara.ai.util;

import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.json.utils.JsonUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import java.util.List;

/**
 * 工具类
 */
public class StrToListUtils {

    /**
     * 将JSON字符串转换为List<Long>
     *
     * @param listStr JSON字符串
     * @return List<Long>
     */
    public static List<Long> parseStrToLongList(String listStr) {
        if (StringUtils.isBlank(listStr)) {
            return null;
        }
        return JsonUtils.parseObject(listStr, new TypeReference<List<Long>>() {
        });
    }

    /**
     * 将List<Long>转换为JSON字符串
     *
     * @param listObj List<Long>
     * @return JSON字符串
     */
    public static String parseLongListToStr(List<Long> listObj) {
        if (listObj == null) {
            return null;
        }
        return JsonUtils.toJsonString(listObj);
    }

    /**
     * 将List<String>转换为JSON字符串
     *
     * @param listObj List<Long>
     * @return JSON字符串
     */
    public static String parseStrListToStr(List<String> listObj) {
        if (listObj == null) {
            return null;
        }
        return JsonUtils.toJsonString(listObj);
    }
}
