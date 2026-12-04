package com.carecode.domain.chatbot.service;

import com.carecode.core.exception.ResourceNotFoundException;
import com.carecode.domain.chatbot.dto.request.ChatbotMessageRequest;
import com.carecode.domain.chatbot.entity.ChatMessage;
import com.carecode.domain.chatbot.entity.ChatSession;
import com.carecode.domain.chatbot.llm.ChatCompletionClient;
import com.carecode.domain.chatbot.rag.CareKnowledgeRetriever;
import com.carecode.domain.chatbot.repository.ChatMessageRepository;
import com.carecode.domain.chatbot.repository.ChatSessionRepository;
import com.carecode.domain.facility.repository.CareFacilityRepository;
import com.carecode.domain.policy.repository.PolicyRepository;
import com.carecode.domain.user.entity.User;
import com.carecode.domain.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("ChatbotService - 소유권과 트랜잭션 경계")
class ChatbotServiceTest {

    @Mock private ChatMessageRepository chatMessageRepository;
    @Mock private ChatSessionRepository chatSessionRepository;
    @Mock private UserRepository userRepository;
    @Mock private PolicyRepository policyRepository;
    @Mock private CareFacilityRepository careFacilityRepository;
    @Mock private CareKnowledgeRetriever knowledgeRetriever;
    @Mock private ChatCompletionClient chatCompletionClient;
    @Mock private TransactionTemplate transactionTemplate;

    @InjectMocks private ChatbotService service;

    private final User me = User.builder().id(1L).userId("user_me").name("나").build();
    private final User other = User.builder().id(2L).userId("user_other").name("남").build();
    private final AtomicBoolean inTransaction = new AtomicBoolean(false);

    @BeforeEach
    void setUp() {
        when(userRepository.findByUserId("user_me")).thenReturn(Optional.of(me));
        when(transactionTemplate.execute(any())).thenAnswer(inv -> {
            inTransaction.set(true);
            try {
                return inv.<TransactionCallback<?>>getArgument(0).doInTransaction(null);
            } finally {
                inTransaction.set(false);
            }
        });
        when(chatSessionRepository.save(any(ChatSession.class))).thenAnswer(inv -> {
            ChatSession s = inv.getArgument(0);
            s.setId(10L);
            return s;
        });
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private ChatbotMessageRequest request(String sessionId) {
        return ChatbotMessageRequest.builder().userId("user_me").message("어린이집 보조금 알려줘").sessionId(sessionId).build();
    }

    @Test
    @DisplayName("LLM 은 트랜잭션 밖에서 호출한다 — 응답을 기다리는 동안 DB 커넥션을 잡지 않는다")
    void llmCalledOutsideTransaction() {
        AtomicBoolean calledInTx = new AtomicBoolean(true);
        when(chatCompletionClient.isAvailable()).thenReturn(true);
        when(chatCompletionClient.generateReply(anyString(), any())).thenAnswer(inv -> {
            calledInTx.set(inTransaction.get());
            return Optional.of("답변");
        });
        ChatSession saved = ChatSession.builder().id(10L).sessionId("s").user(me).messageCount(0).build();
        when(chatSessionRepository.findById(10L)).thenReturn(Optional.of(saved));

        assertThat(service.processMessage(request(null)).getResponse()).isEqualTo("답변");
        assertThat(calledInTx).isFalse();
        assertThat(saved.getMessageCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("'좋은'·'도움' 이 들어간 질문도 감사 인사로 분류하지 않고 LLM 이 답한다")
    void domainQuestionWithBroadWordsReachesLlm() {
        when(chatCompletionClient.isAvailable()).thenReturn(true);
        when(chatCompletionClient.generateReply(anyString(), any())).thenReturn(Optional.of("답변"));
        when(chatSessionRepository.findById(10L)).thenReturn(Optional.of(
                ChatSession.builder().id(10L).sessionId("s").user(me).messageCount(0).build()));

        ChatbotMessageRequest request = ChatbotMessageRequest.builder()
                .userId("user_me").message("좋은 어린이집 추천해줘").build();

        assertThat(service.processMessage(request).getResponse()).isEqualTo("답변");
    }

    @Test
    @DisplayName("남의 세션 ID 로는 메시지를 보낼 수 없다")
    void rejectsOthersSession() {
        ChatSession victims = ChatSession.builder().id(20L).sessionId("victim-session").user(other).messageCount(3).build();
        when(chatSessionRepository.findBySessionId("victim-session")).thenReturn(Optional.of(victims));

        assertThatThrownBy(() -> service.processMessage(request("victim-session")))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(chatMessageRepository, never()).save(any());
        verify(chatCompletionClient, never()).generateReply(anyString(), any());
    }

    @Test
    @DisplayName("남의 메시지에는 피드백을 남길 수 없다")
    void rejectsFeedbackOnOthersMessage() {
        ChatMessage othersMessage = ChatMessage.builder().id(5L).user(other).build();
        when(chatMessageRepository.findById(5L)).thenReturn(Optional.of(othersMessage));

        assertThatThrownBy(() -> service.processFeedback("user_me", 5L, true))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(othersMessage.getIsHelpful()).isNull();
    }

    @Test
    @DisplayName("본인 메시지에는 피드백이 기록된다")
    void recordsFeedbackOnOwnMessage() {
        ChatMessage mine = ChatMessage.builder().id(6L).user(me).build();
        when(chatMessageRepository.findById(6L)).thenReturn(Optional.of(mine));

        service.processFeedback("user_me", 6L, false);

        assertThat(mine.getIsHelpful()).isFalse();
    }
}
