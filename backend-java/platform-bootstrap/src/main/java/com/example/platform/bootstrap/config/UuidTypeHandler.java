package com.example.platform.bootstrap.config;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedTypes;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/**
 * MyBatis UUID TypeHandler（java.util.UUID ↔ PostgreSQL uuid）。
 *
 * <p>MyBatis 3.5 不内置 UUID handler：PostgreSQL JDBC 驱动通过
 * {@code setObject(i, uuid)} / {@code getObject(col, UUID.class)} 直接支持 uuid。
 * 用于 auth_session.session_key / auth_refresh_token.family_key 等列。
 *
 * <p>位于 bootstrap（组合根），通过 {@code mybatis.type-handlers-package} 注册；
 * 不污染 platform-common 的零框架约束。
 */
@MappedTypes(UUID.class)
public class UuidTypeHandler extends BaseTypeHandler<UUID> {

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, UUID parameter, JdbcType jdbcType)
            throws SQLException {
        ps.setObject(i, parameter);
    }

    @Override
    public UUID getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return rs.getObject(columnName, UUID.class);
    }

    @Override
    public UUID getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return rs.getObject(columnIndex, UUID.class);
    }

    @Override
    public UUID getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return cs.getObject(columnIndex, UUID.class);
    }
}