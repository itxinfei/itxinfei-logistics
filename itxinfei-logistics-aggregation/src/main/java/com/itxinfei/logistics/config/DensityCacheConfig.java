package com.itxinfei.logistics.config;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.itxinfei.logistics.DTO.DensityDrilldownDTO;
import com.itxinfei.logistics.DTO.HeatPointDTO;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 热力图查询缓存（《92》§SPEC-3.1/§3.3：Redis @Cacheable 60 秒）。
 *
 * <p>key 由入参 DTO 的 cacheKey() 生成（含全部影响结果的参数）；value 按各 cacheName 声明的
 * JavaType 做 JSON 序列化，未命中才会进入 Service 方法体——方法入口日志即「第二次请求命中缓存」的反证埋点。</p>
 *
 * <p>自带 {@link JsonListSerializer}：spring-data-redis 4.x 的两个 JSON 序列化器均已废弃，
 * 这里显式声明 JavaType，避免反序列化回 LinkedHashMap 导致契约悄悄变形。</p>
 */
@Configuration
@EnableCaching
public class DensityCacheConfig {

    /** 缓存 TTL（秒）：口径对齐《92》§3.1 */
    public static final long CACHE_TTL_SECONDS = 60L;

    private static final String CACHE_HEATMAP = "density";
    private static final String CACHE_DRILLDOWN = "densityDrill";

    @Bean
    public CacheManager cacheManager(RedisConnectionFactory redisConnectionFactory) {
        ObjectMapper objectMapper = new ObjectMapper();
        Map<String, RedisCacheConfiguration> caches = new HashMap<>();
        caches.put(CACHE_HEATMAP, cacheConfiguration(
                new JsonListSerializer(objectMapper, listType(objectMapper, HeatPointDTO.class))));
        caches.put(CACHE_DRILLDOWN, cacheConfiguration(
                new JsonListSerializer(objectMapper, listType(objectMapper, DensityDrilldownDTO.class))));

        return RedisCacheManager.builder(redisConnectionFactory)
                .cacheDefaults(cacheDefaults())
                .withInitialCacheConfigurations(caches)
                .transactionAware()
                .build();
    }

    private static RedisCacheConfiguration cacheDefaults() {
        return RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(Duration.ofSeconds(CACHE_TTL_SECONDS))
                .serializeKeysWith(RedisSerializationContext.SerializationPair.fromSerializer(new StringRedisSerializer()));
    }

    private static RedisCacheConfiguration cacheConfiguration(RedisSerializer<Object> valueSerializer) {
        return cacheDefaults().serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(valueSerializer));
    }

    private static JavaType listType(ObjectMapper objectMapper, Class<?> elementType) {
        return objectMapper.getTypeFactory().constructCollectionType(List.class, elementType);
    }

    /**
     * 固定 JavaType 的 JSON 序列化器：序列化只出纯 JSON，反序列化回到声明的 DTO 类型。
     */
    private static final class JsonListSerializer implements RedisSerializer<Object> {

        private final ObjectMapper objectMapper;
        private final JavaType javaType;

        private JsonListSerializer(ObjectMapper objectMapper, JavaType javaType) {
            this.objectMapper = objectMapper;
            this.javaType = javaType;
        }

        @Override
        public byte[] serialize(Object value) throws SerializationException {
            try {
                return objectMapper.writerFor(javaType).writeValueAsBytes(value);
            } catch (IOException e) {
                throw new SerializationException("热力图缓存序列化失败", e);
            }
        }

        @Override
        public Object deserialize(byte[] bytes) throws SerializationException {
            try {
                return objectMapper.readerFor(javaType).readValue(bytes);
            } catch (IOException e) {
                throw new SerializationException("热力图缓存反序列化失败", e);
            }
        }
    }
}
