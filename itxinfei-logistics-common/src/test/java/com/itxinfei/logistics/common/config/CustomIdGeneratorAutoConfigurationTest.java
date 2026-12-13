package com.itxinfei.logistics.common.config;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.common.utils.IdWorker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 自定义 ID 生成器自动装配单测：工厂方法产出预期类型，且固定 workerId/datacenterId=1。
 */
@DisplayName("自定义ID生成器自动装配")
class CustomIdGeneratorAutoConfigurationTest {

    private final CustomIdGeneratorAutoConfiguration configuration = new CustomIdGeneratorAutoConfiguration();

    @Test
    @DisplayName("idWorker() 产出雪花实例，位段固定 worker=1/datacenter=1")
    void idWorkerBean() {
        IdWorker worker = configuration.idWorker();
        assertNotNull(worker);

        long id = worker.nextId();
        assertEquals(1L, (id >> 12) & 31L, "workerId 固定为 1");
        assertEquals(1L, (id >> 17) & 31L, "datacenterId 固定为 1");
    }

    @Test
    @DisplayName("customIdGenerator(idWorker) 桥接到 MyBatis-Plus 并委托 nextId")
    void customIdGeneratorBean() {
        CustomIdGenerator generator = configuration.customIdGenerator(new IdWorker(1, 1));
        assertNotNull(generator);

        long id = generator.nextId(null);
        assertTrue(id > 0);
    }

    @Test
    @DisplayName("@ConditionalOnClass(IdentifierGenerator) 保证无 MyBatis-Plus 的服务跳过装配")
    void conditionalOnClass() throws NoSuchMethodException {
        var annotation = CustomIdGeneratorAutoConfiguration.class
                .getAnnotation(org.springframework.boot.autoconfigure.condition.ConditionalOnClass.class);
        assertNotNull(annotation);
        assertEquals(1, annotation.value().length);
        assertEquals(IdentifierGenerator.class, annotation.value()[0]);
    }
}
