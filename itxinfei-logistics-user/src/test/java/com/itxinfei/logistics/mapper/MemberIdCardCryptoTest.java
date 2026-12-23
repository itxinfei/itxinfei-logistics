package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.common.config.dynamic.IdCardCipher;
import com.itxinfei.logistics.entity.Member;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 身份证号加密端到端验证（P0-3）：真 MyBatis + 真 MySQL，确认
 * <ul>
 *   <li>落库列里存的是 {@code idenc:} 密文；</li>
 *   <li>MyBatis-Plus 内置 {@code selectById} 经 {@code @TableField(typeHandler)} 自动解密为明文。</li>
 * </ul>
 *
 * <p>数据库地址取环境变量 {@code XINFEI_TEST_DB_HOST}（默认 192.168.20.88），不可达时整类跳过，
 * 不影响无库的 CI。测试数据用固定 ID，前后清理，不污染存量。</p>
 */
class MemberIdCardCryptoTest {

    private static final String HOST = System.getenv().getOrDefault("XINFEI_TEST_DB_HOST", "192.168.20.88");
    private static final String PORT = System.getenv().getOrDefault("XINFEI_TEST_DB_PORT", "3306");
    private static final String DB = System.getenv().getOrDefault("XINFEI_TEST_DB_NAME", "xinfei_tms");
    private static final String USER = System.getenv().getOrDefault("XINFEI_TEST_DB_USER", "root");
    private static final String PASS = System.getenv().getOrDefault("XINFEI_TEST_DB_PASS", "123456");
    private static final String KEY = "it-idcard-key-20261223";
    private static final long TEST_ID = 999000000000000001L;
    /** 随机手机号，避开 member_info.uk_tenant_phone 唯一键与存量数据冲突 */
    private static final String PHONE = "199" + String.format("%08d", System.nanoTime() % 100_000_000L);
    private static final String ID_CARD = "420106199512121234";

    private static HikariDataSource dataSource;
    private static SqlSessionFactory factory;

    /** 仅测试用：显式带 typeHandler 的原生插入（生产走 BaseMapper 即可，无需此方法）。 */
    interface TestMemberMapper extends BaseMapper<Member> {
        @Insert("INSERT INTO member_info (id, tenant_id, phone, nickname, id_card_no, id_card_verify, status, deleted) "
                + "VALUES (#{m.id}, 1, #{m.phone}, #{m.nickname}, "
                + "#{m.idCardNo,typeHandler=com.itxinfei.logistics.common.mybatis.IdCardTypeHandler}, "
                + "#{m.idCardVerify}, #{m.status}, 0)")
        int insertRaw(@Param("m") Member member);

        @Select("SELECT id_card_no FROM member_info WHERE id = #{id}")
        String selectRawIdCard(@Param("id") long id);

        @Insert("DELETE FROM member_info WHERE id = #{id}")
        int deleteRaw(@Param("id") long id);
    }

    @BeforeAll
    static void setUpAll() {
        boolean reachable;
        try (Connection ignored = DriverManager.getConnection(jdbcUrl(), USER, PASS)) {
            reachable = true;
        } catch (Exception e) {
            reachable = false;
        }
        assumeTrue(reachable, "测试库不可达，跳过端到端验证：" + HOST + ":" + PORT);

        IdCardCipher.init(KEY);

        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(jdbcUrl());
        cfg.setUsername(USER);
        cfg.setPassword(PASS);
        cfg.setMaximumPoolSize(2);
        dataSource = new HikariDataSource(cfg);

        MybatisConfiguration mybatisConfig = new MybatisConfiguration();
        Environment env = new Environment("it", new JdbcTransactionFactory(), dataSource);
        mybatisConfig.setEnvironment(env);
        mybatisConfig.addMapper(TestMemberMapper.class);
        factory = new MybatisSqlSessionFactoryBuilder().build(mybatisConfig);
    }

    @AfterAll
    static void tearDownAll() {
        if (dataSource != null) {
            dataSource.close();
        }
        IdCardCipher.init("");
    }

    @BeforeEach
    void cleanBefore() {
        try (SqlSession session = factory.openSession(true)) {
            session.getMapper(TestMemberMapper.class).deleteRaw(TEST_ID);
        }
    }

    @AfterEach
    void cleanAfter() {
        try (SqlSession session = factory.openSession(true)) {
            session.getMapper(TestMemberMapper.class).deleteRaw(TEST_ID);
        }
    }

    @Test
    @DisplayName("落库为 idenc: 密文，selectById 自动解密为明文")
    void cipherRoundTripThroughMybatis() {
        Member m = new Member()
                .setId(TEST_ID)
                .setPhone(PHONE)
                .setNickname("加密测试")
                .setIdCardNo(ID_CARD)
                .setIdCardVerify(1)
                .setStatus(1);

        try (SqlSession session = factory.openSession(true)) {
            TestMemberMapper mapper = session.getMapper(TestMemberMapper.class);
            assertEquals(1, mapper.insertRaw(m));

            // 1) 原始列值必须是密文
            String raw = mapper.selectRawIdCard(TEST_ID);
            assertNotNull(raw);
            assertTrue(raw.startsWith(IdCardCipher.PREFIX), "落库列必须是 idenc: 密文，实际=" + raw);
            assertTrue(raw.length() > ID_CARD.length(), "密文应长于明文");

            // 2) MyBatis-Plus 内置 selectById 走 @TableField typeHandler，应解出明文
            Member loaded = mapper.selectById(TEST_ID);
            assertNotNull(loaded);
            assertEquals(ID_CARD, loaded.getIdCardNo(), "业务读取必须拿到明文");
            assertEquals(PHONE, loaded.getPhone());
        }
    }

    private static String jdbcUrl() {
        return "jdbc:mysql://" + HOST + ":" + PORT + "/" + DB
                + "?useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&characterEncoding=utf8";
    }
}
