package com.carecode.domain.chatbot.service;

import com.carecode.core.annotation.LogExecutionTime;
import com.carecode.core.exception.ResourceNotFoundException;
import com.carecode.domain.chatbot.dto.request.ChatbotMessageRequest;
import com.carecode.domain.chatbot.dto.response.ChatbotMessageResponse;
import com.carecode.domain.chatbot.dto.response.ChatbotChatHistoryDtoResponse;
import com.carecode.domain.chatbot.dto.response.ChatbotSessionDtoResponse;
import com.carecode.domain.chatbot.entity.ChatMessage;
import com.carecode.domain.chatbot.entity.ChatSession;
import com.carecode.domain.chatbot.repository.ChatMessageRepository;
import com.carecode.domain.chatbot.repository.ChatSessionRepository;
import com.carecode.domain.chatbot.llm.ChatCompletionClient;
import com.carecode.domain.chatbot.rag.CareKnowledgeRetriever;
import com.carecode.domain.chatbot.rag.RetrievedContext;
import com.carecode.domain.facility.repository.CareFacilityRepository;
import com.carecode.domain.policy.repository.PolicyRepository;
import com.carecode.domain.user.entity.User;
import com.carecode.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 챗봇 서비스 클래스 육아 관련 챗봇 기능을 제공 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChatbotService {

    private final ChatMessageRepository chatMessageRepository;
    private final ChatSessionRepository chatSessionRepository;
    private final UserRepository userRepository;
    private final PolicyRepository policyRepository;
    private final CareFacilityRepository careFacilityRepository;
    private final CareKnowledgeRetriever knowledgeRetriever;
    private final ChatCompletionClient chatCompletionClient;
    private final TransactionTemplate transactionTemplate;

    // 의도 분석을 위한 키워드 패턴
    // EnumMap 이라 enum 선언 순서로 검사한다. HashMap 이던 때는 "안녕" 처럼 여러 의도에 걸리는
    // 단어의 결과가 해시 순서에 따라 정해졌다.
    private static final Map<ChatMessage.IntentType, List<Pattern>> INTENT_PATTERNS = new EnumMap<>(ChatMessage.IntentType.class);
    
    static {
        // 인사 패턴
        INTENT_PATTERNS.put(ChatMessage.IntentType.GREETING, List.of(
            Pattern.compile("안녕|하이|헬로|반가워|만나서"),
            Pattern.compile("안녕하세요|안녕하신가요|반갑습니다")
        ));
        
        // 질문 패턴
        INTENT_PATTERNS.put(ChatMessage.IntentType.QUESTION, List.of(
            Pattern.compile("무엇|뭐|어떻게|언제|어디서|왜|어떤"),
            Pattern.compile("\\?|\\?\\?|물어보고|궁금해|알려줘")
        ));
        
        // 불만/문의 패턴
        INTENT_PATTERNS.put(ChatMessage.IntentType.COMPLAINT, List.of(
            Pattern.compile("문제|불만|어려워|힘들어|도와줘|해결"),
            Pattern.compile("안되|안돼|오류|에러|버그")
        ));
        
        // 감사 패턴
        INTENT_PATTERNS.put(ChatMessage.IntentType.THANKS, List.of(
            Pattern.compile("감사|고마워|고맙습니다|감사합니다|thank"),
            Pattern.compile("도움|도움이|좋아|좋은")
        ));
        
        // 작별인사 패턴
        INTENT_PATTERNS.put(ChatMessage.IntentType.GOODBYE, List.of(
            Pattern.compile("안녕|잘가|바이|goodbye|bye"),
            Pattern.compile("다음에|나중에|끝|종료")
        ));
        
        // 건강 정보 패턴
        INTENT_PATTERNS.put(ChatMessage.IntentType.HEALTH_INFO, List.of(
            Pattern.compile("건강|병원|의사|약|증상|아프|열|기침"),
            Pattern.compile("예방접종|백신|검진|진찰|치료")
        ));
        
        // 정책 정보 패턴
        INTENT_PATTERNS.put(ChatMessage.IntentType.POLICY_INFO, List.of(
            Pattern.compile("정책|지원|보조금|혜택|혜택|도움"),
            Pattern.compile("신청|지원금|수당|급여|복지")
        ));
        
        // 시설 정보 패턴
        INTENT_PATTERNS.put(ChatMessage.IntentType.FACILITY_INFO, List.of(
            Pattern.compile("어린이집|유치원|보육|시설|원"),
            Pattern.compile("위치|주소|전화|연락처|운영시간")
        ));
        
        // 교육 정보 패턴
        INTENT_PATTERNS.put(ChatMessage.IntentType.EDUCATION_INFO, List.of(
            Pattern.compile("교육|학습|공부|프로그램|강의"),
            Pattern.compile("육아|양육|부모|아이|아동")
        ));
    }

    /**
     * 챗봇 메시지 처리.
     *
     * <p>LLM 호출은 트랜잭션 밖에서 한다. 예전에는 메서드 전체가 트랜잭션이라 Claude 응답을
     * 기다리는 동안(SDK 기본 최대 10분 × 재시도) DB 커넥션을 쥐고 있었고, 운영 풀이 8개라
     * 동시 대화 몇 건으로 사이트 전체 API 가 커넥션 대기에 걸렸다.
     * 그래서 (1) 사용자·세션 확인 → (2) 응답 생성 → (3) 저장 을 짧은 트랜잭션 둘로 나눈다.
     */
    @LogExecutionTime
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ChatbotMessageResponse processMessage(ChatbotMessageRequest request) {
        String message = request.getMessage();

        Conversation conversation = transactionTemplate.execute(status -> {
            User user = resolveUser(request.getUserId());
            return new Conversation(user, getOrCreateSession(user, request.getSessionId()));
        });
        User user = conversation.user();
        ChatSession session = conversation.session();

        ChatMessage.IntentType intentType = analyzeIntent(message);
        double confidence = calculateConfidence(message, intentType);
        String response = generateReply(message, intentType, user);

        ChatMessage saved = transactionTemplate.execute(status -> {
            ChatMessage chatMessage = saveChatMessage(user, session, message, response, intentType, confidence);
            updateSession(session.getId(), message);
            return chatMessage;
        });

        return ChatbotMessageResponse.builder()
                .messageId(saved.getId())
                .response(response)
                .intentType(intentType.name())
                .confidence(confidence)
                .sessionId(session.getSessionId())
                .timestamp(LocalDateTime.now())
                .build();
    }

    // 대화 기록 조회
    @LogExecutionTime
    public List<ChatbotChatHistoryDtoResponse> getChatHistory(String userId, String sessionId, int page, int size) {
        User user = resolveUser(userId);
        Pageable pageable = PageRequest.of(page, size);
        Page<ChatMessage> messages = (sessionId != null && !sessionId.isEmpty())
                ? chatMessageRepository.findByUserAndSessionIdOrderByCreatedAtDesc(user, sessionId, pageable)
                : chatMessageRepository.findByUserOrderByCreatedAtDesc(user, pageable);
        return toHistory(messages.getContent());
    }

    // 세션 목록 조회
    @LogExecutionTime
    public List<ChatbotSessionDtoResponse> getSessions(String userId, int page, int size) {
        User user = resolveUser(userId);
        return toSessions(chatSessionRepository.findByUserOrderByCreatedAtDesc(user, PageRequest.of(page, size)).getContent());
    }

    /**
     * 메시지 피드백. 본인 메시지에만 남길 수 있다.
     *
     * <p>예전에는 메시지 ID 만 받아, 로그인한 누구나 남의 메시지 평가를 바꿀 수 있었다.
     * 남의 메시지는 존재 여부도 드러내지 않도록 없는 것과 같은 404 로 답한다.
     */
    @LogExecutionTime
    @Transactional
    public void processFeedback(String userId, Long messageId, boolean isHelpful) {
        User user = resolveUser(userId);
        ChatMessage message = chatMessageRepository.findById(messageId)
                .filter(m -> m.getUser() != null && user.getId().equals(m.getUser().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("메시지를 찾을 수 없습니다."));
        message.setIsHelpful(isHelpful);
    }

    // 의도 타입별 메시지 조회
    @LogExecutionTime
    public List<ChatbotChatHistoryDtoResponse> getMessagesByIntentType(String userId, ChatMessage.IntentType intentType) {
        return toHistory(chatMessageRepository.findByUserAndIntentTypeOrderByCreatedAtDesc(resolveUser(userId), intentType));
    }

    // 기간별 메시지 조회
    @LogExecutionTime
    public List<ChatbotChatHistoryDtoResponse> getMessagesByDateRange(String userId, LocalDateTime startDate, LocalDateTime endDate) {
        return toHistory(chatMessageRepository.findByUserAndDateRange(resolveUser(userId), startDate, endDate));
    }

    // 도움됨 여부별 메시지 조회
    @LogExecutionTime
    public List<ChatbotChatHistoryDtoResponse> getMessagesByHelpfulStatus(String userId, Boolean isHelpful) {
        return toHistory(chatMessageRepository.findByUserAndIsHelpfulOrderByCreatedAtDesc(resolveUser(userId), isHelpful));
    }

    // 키워드로 메시지 검색
    @LogExecutionTime
    public List<ChatbotChatHistoryDtoResponse> searchMessagesByKeyword(String userId, String keyword) {
        return toHistory(chatMessageRepository.findByUserAndKeyword(resolveUser(userId), keyword));
    }

    // 상태별 세션 조회
    @LogExecutionTime
    public List<ChatbotSessionDtoResponse> getSessionsByStatus(String userId, ChatSession.SessionStatus status) {
        return toSessions(chatSessionRepository.findByUserAndStatusOrderByCreatedAtDesc(resolveUser(userId), status));
    }

    // 기간별 세션 조회
    @LogExecutionTime
    public List<ChatbotSessionDtoResponse> getSessionsByDateRange(String userId, LocalDateTime startDate, LocalDateTime endDate) {
        return toSessions(chatSessionRepository.findByUserAndDateRange(resolveUser(userId), startDate, endDate));
    }

    // 사용자별 세션 수 조회
    @LogExecutionTime
    public long getSessionCountByUser(String userId) {
        return chatSessionRepository.countByUser(resolveUser(userId));
    }

    /**
     * 세션 조회 또는 생성. 남의 세션 ID 를 보내면 거절한다.
     *
     * <p>예전에는 세션 ID 만 맞으면 소유자를 보지 않아, 남의 세션에 메시지를 붙이고
     * 제목을 바꿀 수 있었다.
     */
    private ChatSession getOrCreateSession(User user, String sessionId) {
        if (sessionId == null || sessionId.isEmpty()) {
            return createNewSession(user, generateSessionId());
        }
        return chatSessionRepository.findBySessionId(sessionId)
                .map(session -> {
                    if (session.getUser() == null || !user.getId().equals(session.getUser().getId())) {
                        throw new ResourceNotFoundException("세션을 찾을 수 없습니다.");
                    }
                    return session;
                })
                .orElseGet(() -> createNewSession(user, sessionId));
    }

    // 새 세션 생성
    private ChatSession createNewSession(User user, String sessionId) {
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .user(user)
                .title("새로운 대화")
                .description("챗봇과의 대화 세션")
                .status(ChatSession.SessionStatus.ACTIVE)
                .messageCount(0)
                .lastActivityAt(LocalDateTime.now())
                .createdAt(LocalDateTime.now())
                .build();
        return chatSessionRepository.save(session);
    }

    private String generateSessionId() {
        return "session_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 8);
    }

    private record Conversation(User user, ChatSession session) {}

    /** 컨트롤러는 언제나 인증 주체의 userId 를 넘긴다. */
    private User resolveUser(String userId) {
        return userRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("사용자를 찾을 수 없습니다: " + userId));
    }

    // 의도 분석
    private ChatMessage.IntentType analyzeIntent(String message) {
        String lowerMessage = message.toLowerCase();
        
        for (Map.Entry<ChatMessage.IntentType, List<Pattern>> entry : INTENT_PATTERNS.entrySet()) {
            for (Pattern pattern : entry.getValue()) {
                if (pattern.matcher(lowerMessage).find()) {
                    return entry.getKey();
                }
            }
        }
        
        return ChatMessage.IntentType.UNKNOWN;
    }

    // 신뢰도 계산
    private double calculateConfidence(String message, ChatMessage.IntentType intentType) {
        if (intentType == ChatMessage.IntentType.UNKNOWN) {
            return 0.1;
        }
        
        String lowerMessage = message.toLowerCase();
        int matchCount = 0;
        
        List<Pattern> patterns = INTENT_PATTERNS.get(intentType);
        for (Pattern pattern : patterns) {
            if (pattern.matcher(lowerMessage).find()) {
                matchCount++;
            }
        }
        
        return Math.min(0.9, 0.3 + (matchCount * 0.2));
    }

    /** 응답 생성. DB 에서 관련 정책·시설을 검색해 근거로 넘기고 LLM 이 답하게 한다(RAG) */
    private String generateReply(String message, ChatMessage.IntentType intentType, User user) {
        // 인사·감사·작별처럼 검색이 필요 없는 의도는 정형 응답이 더 빠르고 안정적이다.
        if (intentType == ChatMessage.IntentType.GREETING
                || intentType == ChatMessage.IntentType.THANKS
                || intentType == ChatMessage.IntentType.GOODBYE) {
            return generateResponse(message, intentType, user);
        }

        if (chatCompletionClient.isAvailable()) {
            RetrievedContext context = knowledgeRetriever.retrieve(message);
            Optional<String> llmReply = chatCompletionClient.generateReply(message, context);
            if (llmReply.isPresent()) {
                return llmReply.get();
            }
            log.warn("LLM 응답 생성 실패 - 규칙 기반 응답으로 폴백합니다.");
        }

        return generateResponse(message, intentType, user);
    }

    // 응답 생성 (규칙 기반 폴백)
    private String generateResponse(String message, ChatMessage.IntentType intentType, User user) {
        switch (intentType) {
            case GREETING:
                return generateGreetingResponse(user);
            case QUESTION:
                return generateQuestionResponse();
            case COMPLAINT:
                return generateComplaintResponse();
            case THANKS:
                return generateThanksResponse();
            case GOODBYE:
                return generateGoodbyeResponse();
            case HEALTH_INFO:
                return generateHealthInfoResponse(message);
            case POLICY_INFO:
                return generatePolicyInfoResponse(message);
            case FACILITY_INFO:
                return generateFacilityInfoResponse(message);
            case EDUCATION_INFO:
                return generateEducationInfoResponse(message);
            default:
                return generateDefaultResponse();
        }
    }

    // 인사 응답 생성
    private String generateGreetingResponse(User user) {
        String userName = user.getName() != null ? user.getName() : "게스트";
        return String.format("안녕하세요, %s님! 육아에 관한 궁금한 점이 있으시면 언제든 물어보세요. 건강, 정책, 시설, 교육 등 다양한 정보를 제공해드릴 수 있습니다.", userName);
    }

    // 질문 응답 생성
    private String generateQuestionResponse() {
        return "좋은 질문이네요! 구체적으로 어떤 부분에 대해 알고 싶으신지 말씀해 주시면 더 자세히 답변해드릴 수 있습니다.";
    }

    // 불만/문의 응답 생성
    private String generateComplaintResponse() {
        return "불편하신 점이 있으시군요. 구체적인 상황을 말씀해 주시면 해결 방법을 찾아보겠습니다. 필요하시면 고객센터로 연결해드릴 수도 있습니다.";
    }

    // 감사 응답 생성
    private String generateThanksResponse() {
        return "도움이 되었다니 기쁩니다! 앞으로도 육아에 관한 궁금한 점이 있으시면 언제든 찾아주세요.";
    }

    // 작별인사 응답 생성
    private String generateGoodbyeResponse() {
        return "안녕히 가세요! 언제든 다시 찾아주세요. 육아에 관한 궁금한 점이 생기시면 언제든 도움을 드릴 준비가 되어 있습니다.";
    }

    // 건강 정보 응답 생성
    private String generateHealthInfoResponse(String message) {
        if (message.contains("예방접종") || message.contains("백신")) {
            return "예방접종은 아이의 건강을 지키는 중요한 방법입니다. 연령별 예방접종 일정과 주의사항을 확인해보세요. 구체적인 질문이 있으시면 더 자세히 답변해드릴 수 있습니다.";
        } else if (message.contains("병원") || message.contains("의사")) {
            return "아이가 아프거나 건강상 문제가 있을 때는 소아과 전문의와 상담하는 것이 좋습니다. 주변 소아과 병원 정보를 찾아보시겠어요?";
        } else {
            return "아이의 건강에 관한 궁금한 점이 있으시군요. 예방접종, 건강검진, 질병 관리 등 다양한 건강 정보를 제공해드릴 수 있습니다. 구체적으로 어떤 부분에 대해 알고 싶으신가요?";
        }
    }

    // 정책 정보 응답 생성
    private String generatePolicyInfoResponse(String message) {
        String topPolicies = policyRepository.findPopularPolicies(PageRequest.of(0, 3)).stream()
                .map(p -> "- " + p.getTitle())
                .collect(Collectors.joining("\n"));

        if (message.contains("보조금") || message.contains("지원금")) {
            return "육아 지원금과 보조금 정보를 확인해드릴 수 있어요.\n최근 인기 정책:\n" + topPolicies;
        } else if (message.contains("신청") || message.contains("혜택")) {
            return "신청 가능한 육아 지원 정책을 안내해드릴게요.\n최근 인기 정책:\n" + topPolicies;
        } else {
            return "육아 관련 정책과 지원 제도를 안내해드릴게요.\n최근 인기 정책:\n" + topPolicies;
        }
    }

    // 시설 정보 응답 생성
    private String generateFacilityInfoResponse(String message) {
        String topFacilities = careFacilityRepository.findPopularFacilities(PageRequest.of(0, 3)).stream()
                .map(f -> "- " + f.getName())
                .collect(Collectors.joining("\n"));

        if (message.contains("어린이집") || message.contains("유치원")) {
            return "어린이집/유치원 정보를 안내해드릴 수 있어요.\n추천 시설:\n" + topFacilities;
        } else if (message.contains("위치") || message.contains("주소")) {
            return "주변 육아 시설의 위치 정보를 도와드릴게요.\n추천 시설:\n" + topFacilities;
        } else {
            return "육아 관련 시설 정보를 안내해드릴게요.\n추천 시설:\n" + topFacilities;
        }
    }

    // 교육 정보 응답 생성
    private String generateEducationInfoResponse(String message) {
        if (message.contains("육아") || message.contains("양육")) {
            return "육아와 양육에 관한 다양한 교육 프로그램과 정보를 제공해드릴 수 있습니다. 부모 교육, 양육 스킬, 발달 단계별 놀이 등 어떤 부분에 관심이 있으신가요?";
        } else if (message.contains("프로그램") || message.contains("강의")) {
            return "다양한 육아 교육 프로그램과 강의 정보를 제공해드릴 수 있습니다. 온라인 강의, 오프라인 프로그램, 워크샵 등 어떤 형태의 교육을 찾고 계신가요?";
        } else {
            return "육아 교육에 관한 정보를 제공해드릴 수 있습니다. 부모 교육, 아이 발달, 놀이 방법 등 어떤 부분에 대해 알고 싶으신가요?";
        }
    }

    // 기본 응답 생성
    private String generateDefaultResponse() {
        return "죄송합니다. 질문을 정확히 이해하지 못했습니다. 육아에 관한 건강, 정책, 시설, 교육 등 어떤 부분에 대해 궁금하신지 다시 말씀해 주세요.";
    }

    // 메시지 저장
    private ChatMessage saveChatMessage(User user, ChatSession session, String message, String response, 
                                      ChatMessage.IntentType intentType, double confidence) {
        ChatMessage chatMessage = ChatMessage.builder()
                .user(user)
                .message(message)
                .response(response)
                .messageType(ChatMessage.MessageType.BOT)
                .intentType(intentType)
                .confidence(confidence)
                .sessionId(session.getSessionId())
                .isHelpful(null)
                .createdAt(LocalDateTime.now())
                .build();
        
        return chatMessageRepository.save(chatMessage);
    }

    // 세션 업데이트. 트랜잭션 안에서 다시 읽어 갱신한다(앞 트랜잭션의 객체는 분리 상태다).
    private void updateSession(Long sessionPk, String message) {
        ChatSession session = chatSessionRepository.findById(sessionPk)
                .orElseThrow(() -> new ResourceNotFoundException("세션을 찾을 수 없습니다."));
        session.setMessageCount(session.getMessageCount() + 1);
        session.setLastActivityAt(LocalDateTime.now());

        // 첫 번째 메시지인 경우 제목 설정
        if (session.getMessageCount() == 1) {
            session.setTitle(message.length() > 20 ? message.substring(0, 20) + "..." : message);
        }
    }

    private List<ChatbotChatHistoryDtoResponse> toHistory(List<ChatMessage> messages) {
        return messages.stream().map(this::convertToHistoryResponse).toList();
    }

    private List<ChatbotSessionDtoResponse> toSessions(List<ChatSession> sessions) {
        return sessions.stream().map(this::convertToSessionResponse).toList();
    }

    // 대화 기록 응답 변환
    private ChatbotChatHistoryDtoResponse convertToHistoryResponse(ChatMessage message) {
        return ChatbotChatHistoryDtoResponse.builder()
                .messageId(message.getId())
                .message(message.getMessage())
                .response(message.getResponse())
                .messageType(message.getMessageType().name())
                .intentType(message.getIntentType().name())
                .confidence(message.getConfidence())
                .sessionId(message.getSessionId())
                .isHelpful(message.getIsHelpful())
                .createdAt(message.getCreatedAt())
                .build();
    }

    // 세션 응답 변환
    private ChatbotSessionDtoResponse convertToSessionResponse(ChatSession session) {
        return ChatbotSessionDtoResponse.builder()
                .sessionId(session.getSessionId())
                .title(session.getTitle())
                .description(session.getDescription())
                .status(session.getStatus().name())
                .messageCount(session.getMessageCount())
                .lastActivityAt(session.getLastActivityAt())
                .createdAt(session.getCreatedAt())
                .build();
    }
} 