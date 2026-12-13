package com.itxinfei.logistics.auth.service.v1;

import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.entity.SysLicenseUsage;
import com.itxinfei.logistics.auth.license.DecodedLicense;
import com.itxinfei.logistics.auth.license.LicenseInfo;
import com.itxinfei.logistics.auth.license.LicenseStatus;
import com.itxinfei.logistics.auth.license.LicenseVerifier;
import com.itxinfei.logistics.auth.license.MachineFingerprint;
import com.itxinfei.logistics.auth.mapper.SysLicenseUsageMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * LicenseService 单测：试用计时、正式/应急授权激活与状态机全分支。
 * verifier/fingerprint/mapper 全部 mock，重点锁死「坏码不 500、回落试用」与激活拒绝口径。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("授权状态服务")
class LicenseServiceTest {

    private static final long DAY_MS = 86_400_000L;
    private static final String AUDIENCE = "xinfei-tms";
    private static final String FP = "fp-local-64-hex";
    private static final String RAW = "payload.sig";

    @Mock
    private LicenseVerifier verifier;
    @Mock
    private MachineFingerprint fingerprint;
    @Mock
    private SysLicenseUsageMapper usageMapper;

    private LicenseService service;

    @BeforeEach
    void setUp() {
        lenient().when(fingerprint.get()).thenReturn(FP);
        lenient().when(fingerprint.masked()).thenReturn("masked-fp");
        lenient().when(verifier.currentSource()).thenReturn(LicenseVerifier.KeySource.FILE);
        lenient().when(verifier.readRawKey()).thenReturn(Optional.empty());
        service = new LicenseService(verifier, fingerprint, usageMapper, 7, 7, 14);
    }

    // ---------- 测试夹具 ----------

    private DecodedLicense formal(String machineId, Long expiresAt) {
        DecodedLicense d = new DecodedLicense();
        d.setLicensee("心飞物流");
        d.setType(DecodedLicense.TYPE_ENTERPRISE);
        d.setInstances(3);
        d.setMachineId(machineId);
        d.setIssuedAt(System.currentTimeMillis());
        d.setExpiresAt(expiresAt);
        d.setAud(AUDIENCE);
        return d;
    }

    private DecodedLicense emergency(Long issuedAt, Long expiresAt) {
        DecodedLicense d = new DecodedLicense();
        d.setLicensee("心飞应急");
        d.setType(DecodedLicense.TYPE_EMERGENCY);
        d.setIssuedAt(issuedAt);
        d.setExpiresAt(expiresAt);
        d.setAud(AUDIENCE);
        return d;
    }

    /** 让 status()/activate() 读到一枚指定授权码。 */
    private void givenRawKey(String raw) {
        when(verifier.readRawKey()).thenReturn(Optional.of(raw));
    }

    // ---------- 一、无授权：试用态与计时 ----------

    @Test
    @DisplayName("无授权码回落试用：首见落库、剩余 7 天、来源 NONE")
    void testStatusWithoutKeyReturnsTrial() {
        when(usageMapper.selectById(FP)).thenReturn(null);

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.TRIAL, info.getStatus());
        assertFalse(info.isActivated());
        assertEquals(7, info.getTrialDaysLeft());
        assertEquals("NONE", info.getSource());
        assertEquals(FP, info.getFingerprint());

        ArgumentCaptor<SysLicenseUsage> captor = ArgumentCaptor.forClass(SysLicenseUsage.class);
        verify(usageMapper).insert(captor.capture());
        assertEquals(FP, captor.getValue().getFingerprint());
        assertNotNull(captor.getValue().getFirstSeenAt());
        assertNotNull(captor.getValue().getLastSeenAt());
    }

    @Test
    @DisplayName("试用未到期按首见时间扣减天数")
    void testTrialRemainingCountsFromFirstSeen() {
        SysLicenseUsage exist = new SysLicenseUsage();
        exist.setFingerprint(FP);
        exist.setFirstSeenAt(LocalDateTime.now().minusDays(2));
        exist.setLastSeenAt(LocalDateTime.now().minusDays(2));
        when(usageMapper.selectById(FP)).thenReturn(exist);

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.TRIAL, info.getStatus());
        assertEquals(5, info.getTrialDaysLeft());
        verify(usageMapper).updateById(exist);
    }

    @Test
    @DisplayName("试用超过配置天数转 TRIAL_EXPIRED，剩余 0 天")
    void testTrialExpiredAfterTrialDays() {
        SysLicenseUsage exist = new SysLicenseUsage();
        exist.setFingerprint(FP);
        exist.setFirstSeenAt(LocalDateTime.now().minusDays(8));
        exist.setLastSeenAt(LocalDateTime.now().minusDays(1));
        when(usageMapper.selectById(FP)).thenReturn(exist);

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.TRIAL_EXPIRED, info.getStatus());
        assertFalse(info.isActivated());
        assertEquals(0, info.getTrialDaysLeft());
    }

    // ---------- 二、有授权码：状态机各分支 ----------

    @Test
    @DisplayName("正式码绑本机未到期 → VALID，展示字段完整回填且不再记试用")
    void testStatusValidFormal() {
        givenRawKey(RAW);
        when(verifier.verify(RAW)).thenReturn(formal(FP, System.currentTimeMillis() + 10 * DAY_MS));

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.VALID, info.getStatus());
        assertTrue(info.isActivated());
        assertEquals("心飞物流", info.getLicensee());
        assertEquals(DecodedLicense.TYPE_ENTERPRISE, info.getType());
        assertEquals(3, info.getInstances());
        assertEquals(FP, info.getBoundMachineId());
        assertNotNull(info.getExpiresAt());
        verify(usageMapper, never()).insert(any(SysLicenseUsage.class));
        verify(usageMapper, never()).selectById(anyString());
    }

    @Test
    @DisplayName("expiresAt 缺失视为永久授权")
    void testStatusPermanentWhenNoExpiry() {
        givenRawKey(RAW);
        when(verifier.verify(RAW)).thenReturn(formal(FP, null));

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.VALID, info.getStatus());
        assertTrue(info.getMessage().contains("永久"));
    }

    @Test
    @DisplayName("正式码到期但在宽限期内 → GRACE，仍算已激活")
    void testStatusGraceWithinGraceDays() {
        givenRawKey(RAW);
        when(verifier.verify(RAW)).thenReturn(formal(FP, System.currentTimeMillis() - 2 * DAY_MS));

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.GRACE, info.getStatus());
        assertTrue(info.isActivated());
        assertEquals(5, info.getGraceDaysLeft());
        assertTrue(info.getMessage().contains("宽限期"));
    }

    @Test
    @DisplayName("正式码超宽限期 → EXPIRED，取消激活")
    void testStatusExpiredBeyondGrace() {
        givenRawKey(RAW);
        when(verifier.verify(RAW)).thenReturn(formal(FP, System.currentTimeMillis() - 10 * DAY_MS));

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.EXPIRED, info.getStatus());
        assertFalse(info.isActivated());
    }

    @Test
    @DisplayName("正式码绑其他机器 → MISMATCH，保留签发信息但不激活")
    void testStatusMismatchKeepsDisplayFields() {
        givenRawKey(RAW);
        when(verifier.verify(RAW)).thenReturn(formal("other-machine", System.currentTimeMillis() + DAY_MS));

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.MISMATCH, info.getStatus());
        assertFalse(info.isActivated());
        assertEquals("心飞物流", info.getLicensee(), "MISMATCH 应保留 licensee 供排查");
        assertEquals("other-machine", info.getBoundMachineId());
        assertTrue(info.getMessage().contains("其他机器"));
    }

    @Test
    @DisplayName("已保存授权码验签失败：回落试用并把原因带进 message，不抛 500")
    void testStatusBadSavedKeyFallsBackToTrial() {
        givenRawKey(RAW);
        when(verifier.verify(RAW)).thenThrow(new BizException("授权码签名校验失败（可能已损坏或非本系统签发）"));
        when(usageMapper.selectById(FP)).thenReturn(null);

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.TRIAL, info.getStatus());
        assertFalse(info.isActivated());
        assertTrue(info.getMessage().contains("校验失败"), "message=" + info.getMessage());
        assertEquals("FILE", info.getSource());
    }

    @Test
    @DisplayName("受众不匹配回落试用")
    void testStatusAudienceMismatchFallsBackToTrial() {
        givenRawKey(RAW);
        DecodedLicense d = formal(FP, null);
        d.setAud("other-product");
        when(verifier.verify(RAW)).thenReturn(d);
        when(usageMapper.selectById(FP)).thenReturn(null);

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.TRIAL, info.getStatus());
        assertTrue(info.getMessage().contains("受众"));
    }

    @Test
    @DisplayName("历史 TRIAL 类型码回落试用并提示停用")
    void testStatusLegacyTrialTypeFallsBack() {
        givenRawKey(RAW);
        DecodedLicense d = new DecodedLicense();
        d.setType(DecodedLicense.TYPE_TRIAL);
        d.setAud(AUDIENCE);
        when(verifier.verify(RAW)).thenReturn(d);
        when(usageMapper.selectById(FP)).thenReturn(null);

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.TRIAL, info.getStatus());
        assertTrue(info.getMessage().contains("体验授权码"));
    }

    @Test
    @DisplayName("未知类型回落试用")
    void testStatusUnknownTypeFallsBack() {
        givenRawKey(RAW);
        DecodedLicense d = formal(FP, null);
        d.setType("FOO");
        when(verifier.verify(RAW)).thenReturn(d);
        when(usageMapper.selectById(FP)).thenReturn(null);

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.TRIAL, info.getStatus());
        assertTrue(info.getMessage().contains("未知授权类型"));
    }

    @Test
    @DisplayName("正式码未绑机器回落试用")
    void testStatusFormalWithoutBindingFallsBack() {
        givenRawKey(RAW);
        when(verifier.verify(RAW)).thenReturn(formal(null, System.currentTimeMillis() + DAY_MS));
        when(usageMapper.selectById(FP)).thenReturn(null);

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.TRIAL, info.getStatus());
        assertTrue(info.getMessage().contains("未绑定机器码"));
    }

    @Test
    @DisplayName("应急码有效期内 → EMERGENCY，剩余天数向上取整")
    void testStatusEmergencyValid() {
        givenRawKey(RAW);
        long now = System.currentTimeMillis();
        when(verifier.verify(RAW)).thenReturn(emergency(now, now + 5 * DAY_MS));

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.EMERGENCY, info.getStatus());
        assertTrue(info.isActivated());
        assertEquals(5, info.getEmergencyDaysLeft());
        assertTrue(info.getMessage().contains("应急"));
    }

    @Test
    @DisplayName("应急码缺到期时间降级试用")
    void testStatusEmergencyWithoutExpiryDowngrades() {
        givenRawKey(RAW);
        when(verifier.verify(RAW)).thenReturn(emergency(System.currentTimeMillis(), null));
        when(usageMapper.selectById(FP)).thenReturn(null);

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.TRIAL, info.getStatus());
        assertTrue(info.getMessage().contains("缺少到期时间"));
    }

    @Test
    @DisplayName("应急码已过期 → EXPIRED，无宽限")
    void testStatusEmergencyExpired() {
        givenRawKey(RAW);
        long now = System.currentTimeMillis();
        // issued 与 expires 间隔必须在上限内，否则先命中「超上限」分支而非过期分支
        when(verifier.verify(RAW)).thenReturn(emergency(now - 3 * DAY_MS, now - DAY_MS));

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.EXPIRED, info.getStatus());
        assertFalse(info.isActivated());
        assertEquals(0, info.getEmergencyDaysLeft());
    }

    @Test
    @DisplayName("应急码有效期超上限降级试用")
    void testStatusEmergencyExceedingMaxDowngrades() {
        givenRawKey(RAW);
        long now = System.currentTimeMillis();
        when(verifier.verify(RAW)).thenReturn(emergency(now, now + 15 * DAY_MS));
        when(usageMapper.selectById(FP)).thenReturn(null);

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.TRIAL, info.getStatus());
        assertTrue(info.getMessage().contains("超过上限"));
    }

    // ---------- 三、激活 ----------

    @Test
    @DisplayName("激活空码直接拒绝，不触碰验签器")
    void testActivateRejectsBlank() {
        BizException ex = assertThrows(BizException.class, () -> service.activate("   "));
        assertEquals("请输入授权码", ex.getMessage());
        verifyNoInteractions(verifier);
    }

    @Test
    @DisplayName("环境变量托管时拒绝页面激活")
    void testActivateRejectsEnvManaged() {
        when(verifier.isEnvManaged()).thenReturn(true);

        BizException ex = assertThrows(BizException.class, () -> service.activate(RAW));
        assertTrue(ex.getMessage().contains("环境变量"));
        verify(verifier, never()).saveKey(anyString());
    }

    @Test
    @DisplayName("受众不匹配拒绝激活且不落盘")
    void testActivateRejectsAudience() {
        DecodedLicense d = formal(FP, null);
        d.setAud("other-product");
        when(verifier.verify(RAW)).thenReturn(d);

        BizException ex = assertThrows(BizException.class, () -> service.activate(RAW));
        assertEquals("授权码受众不匹配，非本系统签发", ex.getMessage());
        verify(verifier, never()).saveKey(anyString());
    }

    @Test
    @DisplayName("历史体验码拒绝激活")
    void testActivateRejectsTrialType() {
        DecodedLicense d = new DecodedLicense();
        d.setType(DecodedLicense.TYPE_TRIAL);
        d.setAud(AUDIENCE);
        when(verifier.verify(RAW)).thenReturn(d);

        BizException ex = assertThrows(BizException.class, () -> service.activate(RAW));
        assertTrue(ex.getMessage().contains("体验授权码"));
        verify(verifier, never()).saveKey(anyString());
    }

    @Test
    @DisplayName("应急码缺到期/已过期均拒绝激活")
    void testActivateRejectsBadEmergency() {
        when(verifier.verify(RAW)).thenReturn(emergency(System.currentTimeMillis(), null));
        BizException missing = assertThrows(BizException.class, () -> service.activate(RAW));
        assertTrue(missing.getMessage().contains("缺少到期时间"));

        when(verifier.verify(RAW)).thenReturn(emergency(System.currentTimeMillis() - 20 * DAY_MS,
                System.currentTimeMillis() - DAY_MS));
        BizException expired = assertThrows(BizException.class, () -> service.activate(RAW));
        assertTrue(expired.getMessage().contains("已过期"));
        verify(verifier, never()).saveKey(anyString());
    }

    @Test
    @DisplayName("应急码有效期超上限拒绝激活")
    void testActivateRejectsEmergencyExceedingMax() {
        long now = System.currentTimeMillis();
        when(verifier.verify(RAW)).thenReturn(emergency(now, now + 15 * DAY_MS));

        BizException ex = assertThrows(BizException.class, () -> service.activate(RAW));
        assertTrue(ex.getMessage().contains("超过上限"));
        verify(verifier, never()).saveKey(anyString());
    }

    @Test
    @DisplayName("应急码正常激活：落盘并回到 EMERGENCY 状态")
    void testActivateEmergencySuccess() {
        long now = System.currentTimeMillis();
        DecodedLicense d = emergency(now, now + 5 * DAY_MS);
        givenRawKey(RAW);
        when(verifier.verify(RAW)).thenReturn(d);

        LicenseInfo info = service.activate(RAW);

        verify(verifier).saveKey(RAW);
        assertEquals(LicenseStatus.EMERGENCY, info.getStatus());
        assertTrue(info.isActivated());
    }

    @Test
    @DisplayName("正式码未绑机/绑他人/已过期一律拒绝且不落盘")
    void testActivateRejectsFormalNotBindable() {
        when(verifier.verify(RAW)).thenReturn(formal(null, System.currentTimeMillis() + DAY_MS));
        assertTrue(assertThrows(BizException.class, () -> service.activate(RAW)).getMessage()
                .contains("必须绑定机器码"));

        when(verifier.verify(RAW)).thenReturn(formal("other-machine", System.currentTimeMillis() + DAY_MS));
        assertTrue(assertThrows(BizException.class, () -> service.activate(RAW)).getMessage()
                .contains("其他机器"));

        when(verifier.verify(RAW)).thenReturn(formal(FP, System.currentTimeMillis() - DAY_MS));
        assertTrue(assertThrows(BizException.class, () -> service.activate(RAW)).getMessage()
                .contains("已过期"));

        verify(verifier, never()).saveKey(anyString());
    }

    @Test
    @DisplayName("未知类型正式码拒绝激活")
    void testActivateRejectsUnknownType() {
        DecodedLicense d = formal(FP, null);
        d.setType("FOO");
        when(verifier.verify(RAW)).thenReturn(d);

        BizException ex = assertThrows(BizException.class, () -> service.activate(RAW));
        assertTrue(ex.getMessage().contains("未知授权类型"));
        verify(verifier, never()).saveKey(anyString());
    }

    @Test
    @DisplayName("正式码正常激活：落盘并回到 VALID 状态")
    void testActivateFormalSuccess() {
        givenRawKey(RAW);
        when(verifier.verify(RAW)).thenReturn(formal(FP, System.currentTimeMillis() + 30 * DAY_MS));

        LicenseInfo info = service.activate(RAW);

        verify(verifier).saveKey(RAW);
        assertEquals(LicenseStatus.VALID, info.getStatus());
        assertTrue(info.isActivated());
    }

    // ---------- 四、清除 ----------

    @Test
    @DisplayName("环境变量托管时拒绝清除")
    void testClearRejectsEnvManaged() {
        when(verifier.isEnvManaged()).thenReturn(true);

        BizException ex = assertThrows(BizException.class, () -> service.clear());
        assertTrue(ex.getMessage().contains("环境变量"));
        verify(verifier, never()).deleteKey();
    }

    @Test
    @DisplayName("清除后回到试用态")
    void testClearDeletesAndBackToTrial() {
        when(verifier.deleteKey()).thenReturn(true);
        when(usageMapper.selectById(FP)).thenReturn(null);

        LicenseInfo info = service.clear();

        verify(verifier).deleteKey();
        assertEquals(LicenseStatus.TRIAL, info.getStatus());
    }

    // ---------- 五、首见记录并发兜底 ----------

    @Test
    @DisplayName("首见插入撞唯一键：以已落库记录的首见时间为准")
    void testRecordFirstSeenDuplicateKeyFallback() {
        when(verifier.readRawKey()).thenReturn(Optional.empty());
        when(usageMapper.insert(any(SysLicenseUsage.class))).thenThrow(new DuplicateKeyException("dup"));
        SysLicenseUsage raced = new SysLicenseUsage();
        raced.setFingerprint(FP);
        raced.setFirstSeenAt(LocalDateTime.now().minusDays(3));
        when(usageMapper.selectById(FP)).thenReturn(null, raced);

        LicenseInfo info = service.status();

        assertEquals(LicenseStatus.TRIAL, info.getStatus());
        assertEquals(4, info.getTrialDaysLeft(), "应按并发落库的首见时间计算剩余");
    }

    @Test
    @DisplayName("已有记录只刷新 last_seen，首见时间永不回改")
    void testRecordFirstSeenKeepsFirstSeen() {
        LocalDateTime firstSeen = LocalDateTime.now().minusDays(2);
        SysLicenseUsage exist = new SysLicenseUsage();
        exist.setFingerprint(FP);
        exist.setFirstSeenAt(firstSeen);
        exist.setLastSeenAt(firstSeen);
        when(usageMapper.selectById(FP)).thenReturn(exist);

        service.status();

        ArgumentCaptor<SysLicenseUsage> captor = ArgumentCaptor.forClass(SysLicenseUsage.class);
        verify(usageMapper).updateById(captor.capture());
        assertEquals(firstSeen, captor.getValue().getFirstSeenAt(), "首见时间不得被改写");
        assertTrue(captor.getValue().getLastSeenAt().isAfter(firstSeen), "last_seen 应刷新");
    }
}
