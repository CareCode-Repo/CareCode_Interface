# 빌드 설정의 배경

`build.gradle` 에는 한 줄 요약만 둡니다. 왜 그 값인지, 어떤 일을 겪고 넣었는지는 여기에 적습니다.

## 의존성

| 항목 | 배경 |
|------|------|
| `awssdk:s3` 에서 `netty-nio-client` 제외 | netty 는 비동기 클라이언트용이다. 동기 클라이언트만 쓰므로 `apache-client` 하나로 충분하다. 엔드포인트를 설정으로 받아 AWS S3·MinIO·R2 에 같은 코드가 붙는다 |
| `anthropic-java` 에서 `swagger-annotations` 제외 | SDK 가 끌고 오는 비-jakarta 구버전 `swagger-annotations` 는 springdoc 의 `swagger-annotations-jakarta` 와 패키지가 같다. 먼저 로딩되면 `/api-docs` 가 `NoSuchMethodError` 로 500 이 된다. SDK 는 메타데이터로만 쓴다 |
| `httpclient5` + `resilience4j` | 외부 호출(카카오·공공데이터·알림 웹훅)의 커넥션 풀과 재시도는 HttpClient5, 장애 격리는 서킷브레이커가 맡는다 |
| `shedlock` | 서버를 여러 대 띄워도 배치 작업이 한 대에서만 돌도록 DB 잠금을 건다 |
| OAuth2 클라이언트 스타터 없음 | 카카오 로그인은 REST(`KakaoUtil`)로 직접 처리한다. `spring.security.oauth2.client.registration.kakao.*` 는 자격 증명을 담는 설정값으로만 남아 있다 |
| asciidoctor 없음 | 정적 API 문서를 만들던 시절의 의존성이 사용처 없이 실행 JAR 에 7.5MB 를 차지하고 있었다. 지금은 springdoc 이 런타임에 문서를 만든다(운영 프로파일에서는 비공개) (#29, #33) |
| `h2` (testRuntimeOnly) | 가벼운 스프링 테스트(`application-test.yml`)용 인메모리 DB. 운영 JAR 에는 들어가지 않는다 |
| `archunit-junit5` | 구조 규칙을 테스트로 고정한다. → [구조 규칙](../quality/architecture-rules.md) |
| `testcontainers:minio` | S3 경로를 실제로 테스트한다. AWS 자격증명 없이 돈다 |

## 컴파일

**`options.encoding = 'UTF-8'`** — 소스에 한글 문자열 리터럴이 있다. 인코딩을 지정하지 않으면 Windows(CP949)에서
깨진 채 컴파일되고, 공공데이터 응답의 한글 필드명(`"서비스ID"` 등) 조회가 전부 실패한다.

## 테스트

**`api.version = 1.44`** (#92) — Testcontainers 가 쓰는 docker-java 는 API 버전을 따로 주지 않으면 1.32 로 고정한다.
Docker Engine 29 는 최소 API 가 1.40 이라 이 요청을 400 으로 거부하고, Testcontainers 는 "Docker 를 찾지 못함" 으로
판단해 통합 테스트를 조용히 건너뛴다(`disabledWithoutDocker`). 로컬(Docker Desktop, Engine 29)에서 스키마 정합성
검증이 한 번도 돌지 않던 이유다. 1.44 는 Engine 25 이상이 지원하므로 로컬·CI 모두 안전하다.

**`maxHeapSize = '2g'`** — 통합 테스트가 늘면서 Spring 컨텍스트가 14개까지 떠, 기본 힙으로는 OutOfMemory 로 워커가
죽었다. 컨텍스트마다 JPA·커넥션풀·캐시를 들고 있어 개수가 곧 메모리다.

**`spring.test.context.cache.maxSize = 6`** — 기본값(32)이면 한 번 뜬 컨텍스트가 끝까지 캐시에 남아 테스트 클래스를
추가할 때마다 메모리가 계단식으로 늘어난다. 넘치면 오래된 컨텍스트를 닫는다.

**`openapi.lock.update`** — API 스펙 파일 갱신 스위치. Gradle 속성(`-P`)으로 받아 테스트 JVM 까지 넘긴다.
`-D` 로 주면 Gradle JVM 에만 붙고 테스트 워커에는 전달되지 않는다.

**스키마 검증 skip 경고** — CI 는 `FlywaySchemaValidationTest` 가 skip 되면 빌드를 실패시킨다
(`ci-cd.yml` 의 "Assert schema validation actually ran"). 로컬은 초록불이 뜬 채 지나가서 Docker 가 없거나 연결이
안 되는 걸 아무도 몰랐다. 그래서 로컬에서는 경고를 크게 띄운다. 실패시키지는 않는다 — Docker 없이도 나머지 테스트는
돌려야 한다.

**`liveSyncCheck`** — 외부 API 를 실제로 호출하는 `@Tag("live")` 테스트만 돈다. 네트워크 상태로 기본 빌드가 깨지면
안 되므로 `test` 에서는 뺀다.

## 커버리지

**전체 37%** — 후퇴 방지선(ratchet)이다. 테스트를 늘릴 때마다 함께 올린다. 예전 값 0.01 은 사실상 게이트가 없었다.

**핵심 클래스 60%** — "여기가 조용히 망가지면 사고가 되는가" 로 골랐다.

| 클래스 | 이유 |
|--------|------|
| `CurrentUserFacade` | 본인 확인(소유권). 뚫리면 남의 계정을 조작할 수 있다 |
| `JwtAuthenticationFilter` | 누구로 인증되는지를 정한다 |
| `RateLimitInterceptor` | fail-open 이 깨지면 Redis 장애가 전면 장애가 된다 |
| `EmailVerificationService` | 인증번호 난수·시도 제한 |
| `UserService` | 가입·역할·계정 상태. 0.7% 였던 동안 여기서 P0 가 세 번 나왔다 |
| `AuthServiceImpl` | 카카오 계정 연결. 1% 였고, 검증 안 된 이메일로 남의 계정을 가져갈 수 있었다 (#105) |
| `JwtService`, `ClientIpResolver`, `PageRequestUtil` | 토큰 발급·IP 판별(레이트리밋 키)·페이지 크기 상한 |

경로는 문자열이라 **클래스를 옮기면 경고 없이 검사에서 빠진다.** `CurrentUserFacade` 가 실제로 한동안 그랬다.
클래스를 옮기는 PR 에서는 이 목록도 함께 확인한다.

## 패키징

**`jar` 비활성화** — 실행 JAR(`bootJar`)만 만든다.

**`bootJar` 매니페스트** — 빌드 시각·빌드한 사람을 넣지 않는다. 매 빌드마다 JAR 이 달라져 캐시가 깨지고,
로컬 계정명이 이미지에 남는다.
