package com.carecode.domain.notification.realtime;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;

/**
 * 실시간 알림을 모든 서버 인스턴스로 퍼뜨린다(Redis pub/sub).
 *
 * <p>SSE 연결은 사용자가 붙은 인스턴스의 메모리에만 있다. 서버가 두 대면 A 에서 만든 알림이 B 에 붙은
 * 사용자에게 가지 않는다. 커밋된 알림을 채널에 올리고, 모든 인스턴스(자기 자신 포함)가 받아 자기 연결로만 보낸다.
 *
 * <p>{@code app.notification.stream.fanout=redis} 일 때만 켠다. 꺼져 있으면 예전처럼 이 인스턴스 연결로만 보낸다
 * (단일 인스턴스·테스트). 채널에 올리지 못하면 그 알림은 이 인스턴스 연결로라도 보낸다. 실시간 채널을 놓친
 * 알림도 목록에는 남아 있고, 클라이언트는 재연결 때 목록을 다시 불러온다.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.notification.stream.fanout", havingValue = "redis")
public class NotificationFanout {

    static final ChannelTopic CHANNEL = new ChannelTopic("notifications:created");

    /** 채널에 싣는 형태. 이벤트를 그대로 쓰면 이벤트 구조를 바꿀 때 실행 중인 다른 인스턴스와 어긋난다. */
    record Message(Long userDbId, com.carecode.domain.notification.dto.response.NotificationInfoResponse payload) {
    }

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper jsonMapper;

    /** 채널에 올렸으면 true. 실패하면 호출부가 이 인스턴스 연결로 보낸다. */
    boolean publish(NotificationCreatedEvent event) {
        try {
            redisTemplate.convertAndSend(CHANNEL.getTopic(),
                    jsonMapper.writeValueAsString(new Message(event.userDbId(), event.payload())));
            return true;
        } catch (RuntimeException e) {
            log.warn("실시간 알림 전파 실패 - 이 인스턴스 연결로만 보냅니다. userDbId={}", event.userDbId(), e);
            return false;
        }
    }

    @Bean
    RedisMessageListenerContainer notificationFanoutListener(RedisConnectionFactory connectionFactory,
                                                             NotificationStreamService streamService) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener((message, pattern) -> {
            try {
                Message received = jsonMapper.readValue(
                        new String(message.getBody(), StandardCharsets.UTF_8), Message.class);
                streamService.deliverLocally(new NotificationCreatedEvent(received.userDbId(), received.payload()));
            } catch (RuntimeException e) {
                log.warn("실시간 알림 수신 처리 실패", e);
            }
        }, CHANNEL);
        return container;
    }
}
