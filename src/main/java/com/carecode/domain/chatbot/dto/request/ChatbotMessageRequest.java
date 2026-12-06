package com.carecode.domain.chatbot.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 기본 챗봇 요청 DTO */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChatbotMessageRequest {
    private String userId;
    /** 한 건이 곧 유료 LLM 호출이라 길이에 상한을 둔다. */
    @NotBlank
    @Size(max = 1000)
    private String message;
    private String sessionId;
    private Integer childAge;
    private String context;
}

