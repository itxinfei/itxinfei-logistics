package com.itxinfei.logistics.common.mybatis;

import com.itxinfei.logistics.common.config.dynamic.IdCardCipher;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedTypes;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 证件号字段 MyBatis 类型处理器：写入自动加密、读取自动解密（P0-3 存储加密）。
 *
 * <p>由实体字段以 {@code @TableField(typeHandler = IdCardTypeHandler.class)} 声明后生效，
 * 只对 MyBatis-Plus 内置 CRUD 与声明了该处理器的映射生效；自定义 XML/注解 SQL 若直接拼列名
 * 需要显式指定 {@code typeHandler}，否则读到的是密文。</p>
 *
 * <p>加解密口径见 {@link IdCardCipher}：独立主密钥 + {@code idenc:} 前缀，历史明文兼容。</p>
 */
@MappedTypes(String.class)
public class IdCardTypeHandler extends BaseTypeHandler<String> {

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType)
            throws SQLException {
        ps.setString(i, IdCardCipher.encrypt(parameter));
    }

    @Override
    public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return IdCardCipher.decrypt(rs.getString(columnName));
    }

    @Override
    public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return IdCardCipher.decrypt(rs.getString(columnIndex));
    }

    @Override
    public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return IdCardCipher.decrypt(cs.getString(columnIndex));
    }
}
