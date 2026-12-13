package com.itxinfei.logistics.common;

import com.itxinfei.logistics.common.utils.IdWorker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 自定义主键生成器单测：MyBatis-Plus IdentifierGenerator 委托 IdWorker.nextId。
 */
@DisplayName("雪花主键生成器")
class CustomIdGeneratorTest {

    @Test
    @DisplayName("nextId(entity) 委托 idWorker.nextId()，entity 仅透传不参与计算")
    void testDelegatesToIdWorker() {
        IdWorker worker = mock(IdWorker.class);
        when(worker.nextId()).thenReturn(123456789L);
        CustomIdGenerator generator = new CustomIdGenerator(worker);

        Object entity = new Object();
        assertEquals(123456789L, generator.nextId(entity));
        verify(worker).nextId();
    }
}
