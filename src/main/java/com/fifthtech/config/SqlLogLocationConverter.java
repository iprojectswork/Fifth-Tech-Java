package com.fifthtech.config;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.pattern.TargetLengthBasedClassNameAbbreviator;
import ch.qos.logback.classic.spi.ILoggingEvent;

/**
 * @author RH
 * @ClassName SqlLogLocationConverter
 * @description: 日志头显示 Mapper 位置，没有位置时显示原 logger 名
 * @date 2026年12月06日
 * @version: 1.0
 */
public class SqlLogLocationConverter extends ClassicConverter {

    private static final int LOGGER_LENGTH = 39;

    private final TargetLengthBasedClassNameAbbreviator abbreviator = new TargetLengthBasedClassNameAbbreviator(LOGGER_LENGTH);

    /**
     * @description: 有 Mapper 位置时输出位置，否则输出缩写后的 logger 名
     * @author: RH
     * @date: 2026/12/6 15:15
     * @param: [event]
     * @return: {@link String}
     **/
    @Override
    public String convert(ILoggingEvent event) {
        String location = event.getMDCPropertyMap().get("sqlLocation");
        if (location != null && !location.isEmpty()) {
            return location;
        }
        String loggerName = abbreviator.abbreviate(event.getLoggerName());
        if (loggerName.length() >= 40) {
            return loggerName;
        }
        return String.format("%-40s", loggerName);
    }
}
