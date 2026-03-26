package org.dromara.common.core.formatter;

import org.dromara.common.core.enums.BaseEnum;
import org.springframework.core.convert.converter.Converter;
import org.springframework.core.convert.converter.ConverterFactory;

/**
 * EnumConverterFactory
 *
 * @author zhanggaoxue
 * @since 2025-12-10  14:45:32
 */
public class EnumConverterFactory implements ConverterFactory<String, BaseEnum> {

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BaseEnum> Converter<String, T> getConverter(Class<T> targetType) {
        return new StringToEnumConverter<>(targetType);
    }

    private static class StringToEnumConverter<T extends BaseEnum> implements Converter<String, T> {
        private final Class<T> enumType;

        public StringToEnumConverter(Class<T> enumType) {
            this.enumType = enumType;
        }

        @Override
        public T convert(String source) {
            if (source == null || source.isEmpty()) {
                return null;
            }

            try {
                // 使用Integer.valueOf进行转换，因为AbilityStatus使用的是Integer类型
                return (T) BaseEnum.fromValue(enumType, Integer.valueOf(source));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid value '" + source + "' for enum type " + enumType.getSimpleName());
            }
        }
    }
}
