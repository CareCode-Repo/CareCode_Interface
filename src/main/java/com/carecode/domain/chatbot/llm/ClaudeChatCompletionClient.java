package com.carecode.domain.chatbot.llm;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.carecode.domain.chatbot.rag.RetrievedContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.stream.Collectors;

/** Claude API 기반 챗봇 응답 생성기. API 키가 없으면 비활성 상태로 동작하고, 호출부가 기존 룰 기반 응답으로 폴백한다 */
@Slf4j
@Component
public class ClaudeChatCompletionClient implements ChatCompletionClient {

    private static final String SYSTEM_PROMPT = """
            당신은 육아 지원 플랫폼 '맘편한'의 상담 도우미입니다.

            답변 규칙:
            - 아래 <참고자료>에 있는 내용을 우선 근거로 삼아 답하세요.
            - 참고자료에 없는 내용은 지어내지 말고, 모른다고 말한 뒤 관련 메뉴를 안내하세요.
            - 의료적 판단(진단, 투약, 응급 여부)은 하지 말고 전문의 상담을 권하세요.
            - 한국어로, 3~5문장 이내로 간결하게 답하세요.
            - 정책의 금액이나 신청 방법을 말할 때는 참고자료의 값을 그대로 인용하세요.
            """;

    private final AnthropicClient client;
    private final String model;
    private final long maxTokens;
    private final OutputConfig outputConfig;

    /**
     * @param timeout 요청 한 건의 상한. SDK 기본값(최대 10분, 재시도 2회)을 그대로 두면 한 대화가
     *                수십 분 요청 스레드를 잡는다. 사용자가 기다리는 채팅이므로 짧게 끊고 규칙 기반으로 폴백한다.
     * @param effort  사고 깊이. 3~5문장짜리 FAQ 응답이라 low 로 충분하고, 높으면 사고 토큰이
     *                max-tokens 를 먼저 먹어 답이 잘린다. effort 를 지원하지 않는 모델로 바꿀 때는
     *                빈 값(CHATBOT_EFFORT=)으로 두면 요청에 넣지 않는다.
     */
    public ClaudeChatCompletionClient(
            @Value("${app.chatbot.claude.api-key:}") String apiKey,
            @Value("${app.chatbot.claude.model:claude-opus-5}") String model,
            @Value("${app.chatbot.claude.max-tokens:1024}") long maxTokens,
            @Value("${app.chatbot.claude.timeout:30s}") Duration timeout,
            @Value("${app.chatbot.claude.effort:low}") String effort) {

        this.model = model;
        this.maxTokens = maxTokens;
        this.outputConfig = effort == null || effort.isBlank()
                ? null
                : OutputConfig.builder().effort(OutputConfig.Effort.of(effort.trim())).build();

        if (apiKey == null || apiKey.isBlank()) {
            log.info("Claude API 키가 설정되지 않아 챗봇이 룰 기반 응답으로 동작합니다. "
                    + "(app.chatbot.claude.api-key)");
            this.client = null;
        } else {
            this.client = AnthropicOkHttpClient.builder()
                    .apiKey(apiKey)
                    .timeout(timeout)
                    .maxRetries(1)
                    .build();
            log.info("Claude 챗봇 활성화 - model={}, effort={}, timeout={}", model, effort, timeout);
        }
    }

    @Override
    public boolean isAvailable() {
        return client != null;
    }

    @Override
    public Optional<String> generateReply(String userMessage, RetrievedContext context) {
        if (!isAvailable()) {
            return Optional.empty();
        }

        try {
            MessageCreateParams.Builder builder = MessageCreateParams.builder()
                    .model(model)
                    .maxTokens(maxTokens)
                    .system(SYSTEM_PROMPT)
                    .addUserMessage(buildUserPrompt(userMessage, context));
            if (outputConfig != null) {
                builder.outputConfig(outputConfig);
            }
            MessageCreateParams params = builder.build();

            Message response = client.messages().create(params);

            // 거절이면 본문을 쓰지 않고 규칙 기반 응답으로 넘긴다.
            StopReason stopReason = response.stopReason().orElse(null);
            if (StopReason.REFUSAL.equals(stopReason)) {
                log.warn("Claude 응답 거절 - 규칙 기반 응답으로 폴백합니다.");
                return Optional.empty();
            }
            if (StopReason.MAX_TOKENS.equals(stopReason)) {
                log.warn("Claude 응답이 max-tokens({})에서 잘렸습니다. app.chatbot.claude.max-tokens 를 확인하세요.", maxTokens);
            }

            String text = response.content().stream()
                    .flatMap(block -> block.text().stream())
                    .map(textBlock -> textBlock.text())
                    .collect(Collectors.joining("\n"))
                    .trim();

            return text.isEmpty() ? Optional.empty() : Optional.of(text);
        } catch (Exception e) {
            // LLM 장애가 챗봇 전체를 막지 않도록 폴백을 허용한다.
            log.error("Claude 응답 생성 실패", e);
            return Optional.empty();
        }
    }

    /** 검색된 근거를 프롬프트에 넣는다. 근거가 없으면 그 사실을 명시해 모델이 없는 정보를 지어내지 않게 한다. */
    private String buildUserPrompt(String userMessage, RetrievedContext context) {
        StringBuilder sb = new StringBuilder();
        sb.append("<참고자료>\n");

        if (context == null || context.isEmpty()) {
            sb.append("(관련 등록 정보를 찾지 못했습니다. 일반적인 안내만 하고, 구체적인 정책명이나 시설명은 언급하지 마세요.)\n");
        } else {
            for (RetrievedContext.Snippet snippet : context.getSnippets()) {
                sb.append("- [").append(snippet.getSource()).append("] ")
                        .append(snippet.getTitle()).append(": ")
                        .append(snippet.getContent()).append('\n');
            }
        }

        sb.append("</참고자료>\n\n질문: ").append(userMessage);
        return sb.toString();
    }
}
