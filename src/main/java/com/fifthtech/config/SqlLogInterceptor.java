package com.fifthtech.config;

import org.apache.ibatis.cache.CacheKey;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.mapping.ParameterMode;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Plugin;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.type.TypeHandlerRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.ansi.Ansi8BitColor;
import org.springframework.boot.ansi.AnsiOutput;
import org.springframework.core.Ordered;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;

/**
 * @author RH
 * @ClassName SqlLogInterceptor
 * @description: 打印可跳转的调用位置、填好参数的 SQL 和执行耗时
 * @date 2026年12月06日
 * @version: 1.0
 */
@Intercepts({
        @Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}),
        @Signature(type = Executor.class, method = "query", args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class, CacheKey.class, BoundSql.class})
})
public class SqlLogInterceptor implements Interceptor, Ordered {

    private static final Logger log = LoggerFactory.getLogger("com.fifthtech.sql");

    private static final String SQL_LOCATION = "sqlLocation";

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static final Ansi8BitColor ORANGE = Ansi8BitColor.foreground(214);

    /**
     * @description: 声明插件注册顺序，保证分页改写后再打印 SQL
     * @author: RH
     * @date: 2026/12/6 15:04
     * @param: []
     * @return: int
     **/
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    /**
     * @description: 执行 SQL 后打印调用位置、实参 SQL 和耗时
     * @author: RH
     * @date: 2026/12/6 14:51
     * @param: [invocation]
     * @return: {@link Object}
     **/
    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        Object[] args = invocation.getArgs();
        MappedStatement mappedStatement = (MappedStatement) args[0];
        Object parameter = args[1];
        BoundSql boundSql = args.length == 6 ? (BoundSql) args[5] : mappedStatement.getBoundSql(parameter);
        long startNanos = System.nanoTime();
        try {
            return invocation.proceed();
        } finally {
            long elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;
            if (log.isInfoEnabled()) {
                String sql = AnsiOutput.toString(ORANGE, formatSql(mappedStatement.getConfiguration(), boundSql));
                String elapsed = AnsiOutput.toString(ORANGE, elapsedMillis + " ms");
                MDC.put(SQL_LOCATION, mappedStatement.getId());
                try {
                    log.info("\nat {}\n{}\n{}", callerLocation(), sql, elapsed);
                } finally {
                    MDC.remove(SQL_LOCATION);
                }
            }
        }
    }

    /**
     * @description: 只包装 Executor，其它对象原样返回
     * @author: RH
     * @date: 2026/12/6 15:04
     * @param: [target]
     * @return: {@link Object}
     **/
    @Override
    public Object plugin(Object target) {
        return Plugin.wrap(target, this);
    }

    /**
     * @description: 从调用栈取业务方法位置，供控制台点击跳转
     * @author: RH
     * @date: 2026/12/6 15:20
     * @param: []
     * @return: {@link String}
     **/
    private String callerLocation() {
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            if (frame.getLineNumber() <= 0 || frame.getFileName() == null) {
                continue;
            }
            String className = frame.getClassName();
            if (!className.startsWith("com.fifthtech.") || className.startsWith("com.fifthtech.config.SqlLog")) {
                continue;
            }
            if (className.contains("$$") || className.contains("$Proxy")) {
                continue;
            }
            return frame.getClassName() + "." + frame.getMethodName()
                    + "(" + frame.getFileName() + ":" + frame.getLineNumber() + ")";
        }
        return "unknown";
    }


    /**
     * @description: 把 SQL 占位符替换成实际参数值
     * @author: RH
     * @date: 2026/12/6 15:04
     * @param: [configuration, boundSql]
     * @return: {@link String}
     **/
    private String formatSql(Configuration configuration, BoundSql boundSql) {
        String sql = boundSql.getSql().replaceAll("\\s+", " ").trim();
        List<ParameterMapping> mappings = boundSql.getParameterMappings();
        if (mappings == null || mappings.isEmpty() || sql.indexOf('?') < 0) {
            return sql;
        }
        Object parameter = boundSql.getParameterObject();
        TypeHandlerRegistry typeHandlerRegistry = configuration.getTypeHandlerRegistry();
        MetaObject metaObject = parameter == null ? null : configuration.newMetaObject(parameter);
        StringBuilder filled = new StringBuilder(sql.length() + mappings.size() * 8);
        int searchFrom = 0;
        for (ParameterMapping mapping : mappings) {
            int placeholder = sql.indexOf('?', searchFrom);
            if (placeholder < 0) {
                break;
            }
            filled.append(sql, searchFrom, placeholder);
            if (mapping.getMode() == ParameterMode.OUT) {
                filled.append('?');
            } else {
                filled.append(renderValue(parameterValue(boundSql, parameter, typeHandlerRegistry, metaObject, mapping.getProperty())));
            }
            searchFrom = placeholder + 1;
        }
        filled.append(sql.substring(searchFrom));
        return filled.toString();
    }

    /**
     * @description: 按参数名取出绑定值，优先取额外参数
     * @author: RH
     * @date: 2026/12/6 15:04
     * @param: [boundSql, parameter, typeHandlerRegistry, metaObject, property]
     * @return: {@link Object}
     **/
    private Object parameterValue(BoundSql boundSql, Object parameter, TypeHandlerRegistry typeHandlerRegistry,
                                  MetaObject metaObject, String property) {
        if (boundSql.hasAdditionalParameter(property)) {
            return boundSql.getAdditionalParameter(property);
        }
        if (parameter == null) {
            return null;
        }
        if (typeHandlerRegistry.hasTypeHandler(parameter.getClass())) {
            return parameter;
        }
        if (metaObject != null && metaObject.hasGetter(property)) {
            return metaObject.getValue(property);
        }
        return null;
    }

    /**
     * @description: 把参数值转成可拼进 SQL 的字面量
     * @author: RH
     * @date: 2026/12/6 15:04
     * @param: [value]
     * @return: {@link String}
     **/
    private String renderValue(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        if (value instanceof LocalDateTime localDateTime) {
            return quote(DATE_TIME.format(localDateTime));
        }
        if (value instanceof LocalDate localDate) {
            return quote(DATE.format(localDate));
        }
        if (value instanceof LocalTime localTime) {
            return quote(TIME.format(localTime));
        }
        if (value instanceof Timestamp || value instanceof java.sql.Date || value instanceof java.sql.Time) {
            return quote(value.toString());
        }
        if (value instanceof Date date) {
            return quote(DATE_TIME.format(LocalDateTime.ofInstant(Instant.ofEpochMilli(date.getTime()), ZoneId.systemDefault())));
        }
        if (value instanceof byte[] bytes) {
            return quote("<binary " + bytes.length + " bytes>");
        }
        return quote(value.toString());
    }

    /**
     * @description: 给字符串参数加单引号，并转义内容里的单引号
     * @author: RH
     * @date: 2026/12/6 15:04
     * @param: [text]
     * @return: {@link String}
     **/
    private String quote(String text) {
        return "'" + text.replace("'", "''") + "'";
    }
}
