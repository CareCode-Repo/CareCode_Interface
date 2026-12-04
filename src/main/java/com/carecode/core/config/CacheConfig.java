package com.carecode.core.config;

import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Redis 캐시 설정.
 * spring.cache.type=none 이면 이 설정을 만들지 않는다 — 그렇지 않으면 Redis 없이 로컬·테스트 구동이 불가능하다.
 */
@Configuration
@EnableCaching
@ConditionalOnProperty(name = "spring.cache.type", havingValue = "redis", matchIfMissing = true)
public class CacheConfig {

    // 기본 캐시 설정
    private RedisCacheConfiguration defaultCacheConfig() {
        return RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(Duration.ofMinutes(10)) // 기본 TTL: 10분
                .serializeKeysWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(new StringRedisSerializer()))
                .serializeValuesWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(cacheValueSerializer()))
                .disableCachingNullValues(); // null 값은 캐싱하지 않음
    }

    /**
     * 캐시 값 직렬화기. 역직렬화 때 구체 타입을 복원하려고 타입 정보를 싣되, 허용 패키지를 묶어 둔다
     * (아무 타입이나 허용하면 캐시에 쓰인 값으로 임의 클래스를 만들 수 있다).
     * Jackson 3 은 java.time 을 기본 지원하고 날짜를 ISO 문자열로 쓴다 — 예전 JavaTimeModule 설정이 필요 없다.
     */
    private GenericJacksonJsonRedisSerializer cacheValueSerializer() {
        return GenericJacksonJsonRedisSerializer.builder()
                .enableDefaultTyping(BasicPolymorphicTypeValidator.builder()
                        .allowIfSubType("com.carecode.")
                        .allowIfSubType("java.util.")
                        .allowIfSubType("java.time.")
                        .build())
                .build();
    }

    // 캐시별 TTL 설정
    @Bean
    public CacheManager cacheManager(RedisConnectionFactory factory) {
        Map<String, RedisCacheConfiguration> cacheConfigurations = new HashMap<>();
        
        // 건강 기록 캐시: 5분
        cacheConfigurations.put("healthRecords", defaultCacheConfig()
                .entryTtl(Duration.ofMinutes(5)));
        
        // 정책 캐시: 30분 (변경 빈도가 낮음)
        cacheConfigurations.put("policy", defaultCacheConfig()
                .entryTtl(Duration.ofMinutes(30)));
        
        // 돌봄 시설 캐시: 15분
        cacheConfigurations.put("careFacility", defaultCacheConfig()
                .entryTtl(Duration.ofMinutes(15)));
        
        // 사용자 정보 캐시: 10분
        cacheConfigurations.put("user", defaultCacheConfig()
                .entryTtl(Duration.ofMinutes(10)));
        
        // 통계 데이터 캐시: 1분 (자주 변경됨)
        cacheConfigurations.put("statistics", defaultCacheConfig()
                .entryTtl(Duration.ofMinutes(1)));
        
        return RedisCacheManager.builder(factory)
                .cacheDefaults(defaultCacheConfig())
                .withInitialCacheConfigurations(cacheConfigurations)
                .transactionAware() // 트랜잭션 인식
                .build();
    }
}

