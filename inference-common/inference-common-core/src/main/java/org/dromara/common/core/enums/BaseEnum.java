package org.dromara.common.core.enums;

/**
 * BaseEnum
 *
 * @author zhanggaoxue
 * @since 2025-12-10  14:37:38
 */
public interface BaseEnum<T> {

    /**
     * 获取枚举值
     *
     * @return 枚举值
     */
    T getCode();

    /**
     * 获取枚举名称
     *
     * @return 枚举名称
     */
    String getName();

    /**
     * 根据值获取枚举实例
     *
     * @param value 枚举值
     * @return 枚举实例
     */
    static <E extends BaseEnum<T>, T> E fromValue(Class<E> enumClass, T value) {
        E[] enumConstants = enumClass.getEnumConstants();
        for (E e : enumConstants) {
            if (e.getCode().equals(value)) {
                return e;
            }
        }
        throw new IllegalArgumentException("No enum constant " + enumClass.getSimpleName() + "." + value);
    }
}
