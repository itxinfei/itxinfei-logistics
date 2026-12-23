package com.itxinfei.logistics.common.mybatis;

import com.itxinfei.logistics.common.config.dynamic.IdCardCipher;
import org.apache.ibatis.type.JdbcType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.sql.PreparedStatement;
import java.sql.ResultSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 证件号 TypeHandler 桥接测试：确认写入走加密、读取走解密，业务拿到的始终是明文。
 */
class IdCardTypeHandlerTest {

    private static final String KEY = "unit-test-idcard-key-20261223";
    private static final String ID_CARD = "420106199512121234";

    private final IdCardTypeHandler handler = new IdCardTypeHandler();

    @BeforeEach
    void setUp() {
        IdCardCipher.init(KEY);
    }

    @AfterEach
    void tearDown() {
        IdCardCipher.init("");
    }

    @Test
    @DisplayName("写入数据库时自动加密为 idenc: 密文")
    void setParameterEncrypts() throws Exception {
        PreparedStatement ps = mock(PreparedStatement.class);

        handler.setParameter(ps, 3, ID_CARD, JdbcType.VARCHAR);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(ps).setString(eq(3), captor.capture());
        assertTrue(captor.getValue().startsWith(IdCardCipher.PREFIX), "落库值必须是密文");
        assertEquals(ID_CARD, IdCardCipher.decrypt(captor.getValue()));
    }

    @Test
    @DisplayName("按列名读取时自动解密为明文")
    void getResultByColumnNameDecrypts() throws Exception {
        String cipher = IdCardCipher.encrypt(ID_CARD);
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("id_card_no")).thenReturn(cipher);

        assertEquals(ID_CARD, handler.getResult(rs, "id_card_no"));
    }

    @Test
    @DisplayName("按列下标读取时自动解密为明文")
    void getResultByColumnIndexDecrypts() throws Exception {
        String cipher = IdCardCipher.encrypt(ID_CARD);
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString(anyInt())).thenReturn(cipher);

        assertEquals(ID_CARD, handler.getResult(rs, 7));
    }
}
