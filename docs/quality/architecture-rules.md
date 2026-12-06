# 구조 규칙

> 관련 이슈: #132

## 왜

이 저장소가 지저분해진 방식은 "로직이 엉킴" 이 아니라 **같은 일을 여러 방식으로 하게 된 것** 입니다.

| 증상 | 수치 |
|------|------|
| 예외 체계 | `CareServiceException` 96건 · `BusinessException` 51건 · 도메인 전용 94건 |
| `catch (Exception e)` 로 원인 덮어쓰기 | ChatbotService 11회 · HealthService 10회 |
| `Map<String, Object>` 응답 | 컨트롤러 24곳 (OpenAPI 에 타입이 `object` 로만 나간다) |
| 소유권 검증 구현 | 3곳 (`ChildService` · `GrowthChartService` · `HealthService`) |
| 다른 도메인 리포지토리 직접 참조 | `UserRepository` 24곳 · `ChildRepository` 12곳 |
| 거대 서비스 | HealthService 977줄 · UserService 626 · CommunityService 616 |

한 번 정리해도 **다음 기능에서 다시 섞이면 의미가 없습니다.** 그래서 규칙을 먼저 테스트로 고정했습니다.

## 방식 — 지금 위반은 baseline 으로 묶는다

ArchUnit 의 `FreezingArchRule` 을 씁니다.

- 현재 위반 목록을 `archunit-baseline/` 에 저장하고 **함께 커밋** 합니다.
- **새 위반만** 빌드를 실패시킵니다. 전부 고칠 때까지 규칙 도입을 미루지 않아도 됩니다.
- 기존 위반을 고치면 목록에서 자동으로 빠집니다. **baseline 줄 수가 리팩터링 진척도** 입니다.

```bash
./gradlew test --tests '*ArchitectureRulesTest'
```

## 규칙과 현재 위반

진척: **489건(0단계) → 364건(4a) → 331건(6) → 291건(7) → 241건(8단계) → 238건(감사 수정) → 0건(9단계)**.
모든 규칙의 baseline 이 비어 있습니다. 이제 baseline 은 "고칠 목록" 이 아니라 **새 위반을 막는 선**입니다.

> 세는 법: `archunit-baseline/` 에는 규칙별 위반 파일 외에 색인 파일 `stored.rules` 도 있습니다.
> `cat archunit-baseline/* | wc -l` 은 색인 줄을 함께 세므로 실제 위반보다 크게 나옵니다.
>
> 새 규칙을 더하면 첫 실행에서 그때의 위반이 **조용히 baseline 에 들어갑니다**(`allowStoreCreation=true`).
> 규칙을 더한 PR 에서는 새로 생긴 baseline 파일이 비어 있는지 반드시 확인하세요.

| 규칙 | 위반 | 뜻 |
|------|------|-----|
| 다른 도메인의 리포지토리를 직접 쓰지 않는다 | **0** | 9단계에서 해소. 다른 도메인의 데이터는 그 도메인 `app` 의 입구로 받는다 |
| 도메인 사이에 순환 의존이 없다 | **0** | 9단계에서 추가. user 가 health·community 등을 알던 역방향을 끊었다 |
| core 는 domain·external·조합 계층을 의존하지 않는다 | **0** | 8단계(기반 패키지) → 9단계에서 core 전체로 넓혔다 |
| external 은 domain·조합 계층을 의존하지 않는다 | **0** | 9단계에서 추가. 적재 코드를 `sync` 로 뺐다 |
| domain 은 조합 계층(sync·batch·devtools)을 의존하지 않는다 | **0** | 9단계에서 추가 |
| 도메인 패키지 이름은 소문자다 | **0** | `careFacility`→`facility` 로 해소 (1b 단계) |
| 컨트롤러는 리포지토리를 직접 쓰지 않는다 | **0** | 7단계에서 해소 |
| 매퍼는 리포지토리를 쓰지 않는다 | **0** | 9단계에서 해소 (`CommunityMapper` 의 댓글 조회를 서비스로) |
| core 에는 컨트롤러가 없다 | **0** | 1a 에서 도메인으로 옮기고, 3a 에서 중복이라 삭제 |
| 도메인은 SecurityContextHolder 를 직접 쓰지 않는다 | **0** (파사드 제외) | principal 모양이 바뀌면 고칠 곳이 흩어진다(시설 API 500 의 원인) |
| 서비스·리포지토리는 컨트롤러를 의존하지 않는다 | **0** | 층 방향은 이미 지켜지고 있다 |
| 엔티티는 DTO·컨트롤러를 의존하지 않는다 | **0** | 매핑 경계는 지켜지고 있다 |

마지막 두 줄이 0 인 것이 중요합니다 — **층 구조 자체는 맞습니다.** 문제는 같은 층 안에서 경계를 지키지 않는 쪽입니다.

## core 를 이름이 뜻을 말하는 자리로 쪼갰다 (1단계)

`core` 라는 한 패키지에 성격이 다른 셋이 섞여 있었습니다.

| 성격 | 내용 | 도메인을 아는가 |
|------|------|-----------------|
| 기반 | 보안·웹·설정·저장소·유틸·예외·모니터링 | 몰라야 한다 |
| 조합 | 공공데이터 연동·배치·지오코딩 | **아는 게 본질이다** (도메인 참조 47건) |
| 도메인 | 시설 공개 API 컨트롤러 2개, 지원금 계산기 | 도메인이다 |

조합 코드가 "공통 기반" 자리에 있으면, 규칙을 세울 수도 없고(도메인 참조가 정상이므로)
새로 온 사람은 "core 는 뭐든 넣는 곳" 으로 읽습니다. 그래서 이름이 뜻을 말하도록 옮겼습니다.

| 전 | 후 | 무엇인가 |
|----|----|----------|
| `core/client` | `external/publicdata` | 외부 공공데이터 연동·동기화 |
| `core/geocoding` | `external/geocoding` | 외부 좌표 변환 |
| `core/scheduler` | `batch` | 주기 작업 |
| `core/devtools` | `devtools` | 개발용 샘플 데이터 |
| `core/benefit` | `domain/policy/benefit` | policy 만 쓰는 도메인 로직이었다 |
| `core/controller/CareFacilityApiController` | `domain/careFacility/controller` | 373줄짜리 시설 공개 API |
| `core/client/controller/PublicDataController` | `domain/careFacility/controller` | 같은 성격 |
| `core/controller/BaseController` | `core/web` | 패키지 해체 |

`integration` 이라는 이름은 쓰지 않았습니다. 테스트 쪽에서 이미 "통합 테스트" 뜻으로 쓰고 있어
같은 이름이 두 뜻으로 읽힙니다.

### 총 위반은 줄지 않았다 (489 → 489)

솔직하게 적어 둡니다. "core 에 컨트롤러" 2건이 **`careFacility` 네이밍 위반 2건으로 옮겨 간 것**입니다.
옮긴 코드가 이제 도메인 규칙의 대상이 되기 때문입니다. 숫자가 줄어드는 것은 다음 단계
(`careFacility`→`facility`, 98건 일괄)에서 나옵니다.

이 단계의 값은 숫자가 아니라 **규칙을 세울 수 있는 구조가 된 것** 입니다. 조합 코드가 기반에서 빠졌으니
"기반은 도메인을 모른다" 를 예외 없이 적용할 수 있습니다.

### 파일을 옮기면 baseline 을 다시 떠야 한다

위반 설명에 클래스 경로가 들어가므로, 같은 문제라도 파일을 옮기면 **새 위반으로 잡힙니다.**
이동 PR 에서는 `freeze.refreeze=true` 로 한 번 다시 뜨고, 규칙별 숫자가 늘지 않았는지 확인한 뒤
다시 `false` 로 돌려놓습니다(그래야 CI 가 진짜 새 위반을 잡습니다).

## 같은 일을 하는 입구를 지웠다 (3a 단계)

`Map<String, Object>` 응답 24곳을 타입으로 바꾸려고 하나씩 읽다가, 그중 7곳은 **타입을 붙일 값이
아니라는 것**을 알았습니다. 이미 같은 일을 하는 다른 엔드포인트가 있었습니다.

| 지운 것 | 같은 일을 하는, 남겨 둔 것 | 왜 지웠나 |
|---------|---------------------------|-----------|
| `POST /api/public/care-facilities/sync-all` | `POST /api/admin/public-data/facilities/sync` | 컨트롤러가 리포지토리에 직접 쓰고 페이지 루프를 돌렸다. 남긴 쪽은 `SyncResult` 와 신선도 이력을 남긴다 |
| `GET /api/public/care-facilities/swagger/sync` | 같음 | 위를 GET 으로 한 번 더 노출한 것. **GET 이라 브라우저 접속만으로 DB 쓰기가 실행됐다** |
| `GET /api/public/care-facilities/swagger/db-facilities` | `GET /facilities` | 응답을 `success`/`message` 로 한 겹 더 싸기만 했다 |
| `GET /api/public/care-facilities/swagger/stats` | `GET /facilities/statistics` | 같음 |
| `GET /notifications/settings/{userId}` | `GET /notifications/preferences` | 고정값을 돌려줬다 (이메일 켬, 조용한 시간 22:00–08:00) |
| `PUT /notifications/settings/{userId}` | `PUT /notifications/preferences/...` | **받은 값을 그대로 돌려주고 저장하지 않았다** |
| `GET /notifications/statistics/{userId}` | `GET /notifications/stats` | 우선순위 분포 `HIGH=5, NORMAL=15, LOW=5`, 일별 건수 `2024-01-15: 3` 이 코드에 박혀 있었다 |

마지막 세 개가 이 단계의 핵심입니다. 응답이 그럴듯하면 프런트는 **설정이 저장된다고 읽습니다.**
타입을 붙이면 그 거짓이 스펙에 정식으로 올라가므로, 타입화가 아니라 삭제가 맞습니다.

입구가 둘이면 보안 설정도 둘입니다. 실제로 `/api/public/care-facilities/**` 가 통째로 `permitAll`
이어서, 그 아래 동기화 트리거까지 열려 있었고 경로별로 `hasRole("ADMIN")` 을 덧붙여 막아 둔
상태였습니다. 중복을 지우면서 그 예외 설정도 함께 사라졌습니다.

되살아나는 것을 막으려고 `AccessControlContractTest.duplicateMappingsRemoved` 가 일곱 경로를
모두 두드려 404/405 를 확인합니다(복사·붙여넣기로 돌아오기 쉬운 종류입니다).
OpenAPI 스펙은 237 → 231 경로가 됐습니다.

## `Map` 응답을 타입으로 바꿨다 (3b 단계)

컨트롤러가 `Map<String, Object>` 를 돌려주면 OpenAPI 에는 `type: object` 만 남습니다. 키도 타입도
스펙에 없으니, 공들여 만든 프런트 계약 대조(`openapi-contract.test.ts`)가 그 경로에서는 **경로가
있는지만** 확인하고 응답은 아무것도 확인하지 못합니다.

3a 에서 7곳을 지우고 남은 17곳을 레코드로 바꿨습니다.

| 어디 | DTO |
|------|-----|
| 대기 등록·내 대기 목록 | `WaitlistRegisterResponse`, `WaitlistEntryResponse` |
| 좋아요·북마크 토글·개수 | `PostLikeToggleResponse`, `PostBookmarkToggleResponse`, `PostLikeCountResponse`, `PostBookmarkCountResponse` |
| 카카오 로그인 URL | `KakaoLoginUrlResponse` |
| 연계 추천 | `HealthRecommendationResponse` |
| 공공데이터 동기화 4종·좌표 보정·빈자리/마감 알림 | `SyncResultResponse`, `GeocodingResultResponse`, `VacancyNotifyResponse`, `DeadlineNotifyResponse` |
| 주기 작업 상태·예측 정확도 측정 | `SyncStatusResponse`, `ForecastAccuracyMeasureResponse` |
| 정책 검증·지역별 검증 현황 | `PolicyVerificationResponse`, `RegionVerificationStatusResponse` |
| 어드민 대시보드·예약 대시보드 | `AdminDashboardResponse`, `AdminBookingDashboardResponse` |
| 내 데이터 내려받기 | `MyDataExportResponse` |

### 바꾸면서 깨질 수 있는 지점은 키 이름이다

`Map.put("isLiked", ...)` 는 키를 그대로 쓰지만, 같은 값을 Lombok `@Getter` 클래스의
`boolean isLiked` 로 담으면 Jackson 이 `is` 를 떼어 **키가 `liked` 로 나갑니다.** 프런트는
`isLiked` 를 `z.boolean()` 으로 필수로 읽으므로 그 순간 토글이 파싱 단계에서 깨집니다.
이 프로젝트는 같은 사고를 `isRead`·`isAnonymous`·`zScore` 로 이미 겪었습니다.

레코드는 컴포넌트 이름을 그대로 키로 쓰므로 지금은 문제가 없습니다(실제로 확인했습니다 —
`{"isLiked":true,"likeCount":7}`). 다만 나중에 클래스로 바꾸면 되살아나므로 `@JsonProperty` 를
명시해 두었고, `JsonFieldNameContractTest` 가 **바꾼 응답 전부의 키 집합**을 고정합니다.
키가 빠지는 것뿐 아니라 **늘어나는 것도** 계약 변경이므로 `containsExactlyInAnyOrder` 로 봅니다.

### 한 군데는 값도 고쳤다

내 데이터 내려받기의 자녀 생일·성별이 `String.valueOf()` 를 거쳐, 값이 없으면 `"null"` 이라는
**문자열**로 내려갔습니다. 열람권 행사로 받은 파일에 `"null"` 이 적혀 있는 셈입니다.
이제 없는 값은 `null` 로 보냅니다(프런트는 받은 JSON 을 그대로 파일로 저장합니다).

### 숫자

- OpenAPI 스키마: 134 → **158** 개 (경로 수는 그대로 231)
- 프런트가 `z.record(z.unknown())` 으로 받던 내려받기 응답에 처음으로 모양이 생겼다
- 전체 테스트 **616개, 실패 0**

## 자녀 조회에 입구를 만들었다 (4a 단계)

도메인 경계 위반 268건 중 자녀·사용자 리포지토리 직접 참조가 가장 큰 덩어리였습니다. 자녀는
`user` 도메인에 속하는데, 쓰는 쪽은 health·policy·facility 입니다. 지금까지는 그 도메인들이
`ChildRepository` 를 그냥 주입해 썼고, 그 결과 두 가지가 복제됐습니다.

### 1. 소유권 검증이 세 벌이었고, 답이 셋으로 갈렸다

"이 아이가 내 아이인가" 를 세 군데가 각자 구현하고 있었습니다. 그런데 **같은 질문에 대한 답이
경로마다 달랐습니다.**

| 경로 | 남의 아이를 요청하면 | 문제 |
|------|---------------------|------|
| `/children/…` | 404 | 맞는 동작 |
| `HealthService.assertChildOwnedByUser` | 403 | **그 자녀가 존재한다는 사실을 알려준다.** ID 를 훑으면 "이 번호는 누군가의 자녀" 목록을 만들 수 있다 |
| `/health/vaccines/schedule`, `/health/checkups/schedule` | **500** | 위 403 이 `catch (Exception e)` 에 걸려 `CareServiceException` 으로 덮였다. 권한 거부가 서버 장애로 집계되고, 클라이언트는 자기가 잘못 보냈다는 걸 알 수 없다 |

`ChildOwnershipContractTest` 가 여섯 경로를 전부 두드려 **404** 를 확인합니다. 테스트를 먼저
쓰니 500 두 건이 바로 드러났습니다(`expected: 404 but was: 500`).

함께 고친 것: `HealthService` 의 `catch (Exception e)` 10곳 중 8곳에 우리 예외를 그대로
통과시키는 `catch (CareCodeException e) { throw e; }` 를 넣었습니다. 없으면 404·403 이 전부
500 으로 덮입니다. (Slack 알림까지는 가지 않았습니다 — 알림은 최후 핸들러에서만 울리고
`CareServiceException` 은 자기 핸들러가 있습니다. 테스트로 확인했습니다.)

### 2. 월령 계산이 다섯 벌이었다

정책 추천·지원금 비교·마감 알림·제보 요청·대기 등록이 모두
`ChronoUnit.MONTHS.between(child.getBirthDate(), today)` 를 각자 들고 있었고, **생일이 없을 때의
처리가 곳마다 달랐습니다**(제외 / 0 / 통과). 월령은 추천 결과를 좌우하는 입력이라, 복제된 계산이
하나만 어긋나면 같은 아이에게 다른 정책이 나옵니다.

`ChildView.ageMonths(기준일)` 한 곳으로 모았습니다. 생일이 없으면 `null` 이고, **`null` 을 0 으로
바꾸지 않습니다** — 0개월로 바꾸면 "갓 태어난 아이" 로 읽혀 신생아 정책이 추천됩니다.

판단은 여전히 호출하는 쪽이 합니다. 마감 알림만 "생일을 모르면 배제하지 않는다" 로 다르게
처리하는데, 놓친 손해가 성가심보다 크다는 판단이라 의도된 차이입니다. 계산은 하나, 판단은 각자.

### 입구의 모양

```java
public interface ChildDirectory {
    List<ChildView> childrenOf(Long userId);
    ChildView requireOwnedChild(Long childId, Long parentUserId);  // 없는 자녀와 남의 자녀를 구분하지 않는다
}
```

엔티티가 아니라 `ChildView`(읽기 전용 값)를 돌려줍니다. 쓰는 쪽이 자녀 정보를 고치거나
`child.getUser()` 로 사용자 정보까지 타고 들어가는 일이 없습니다.

### 곁에서 드러난 것

- `FacilityWaitlist.child` 가 `@ManyToOne Child` 였는데 **읽는 곳이 없었습니다.** CHILD_ID 를 채우는
  용도뿐이라 바로 위 `facilityId` 와 같은 방식(`Long childId`)으로 맞췄습니다. DB 외래키와 중복 등록
  제약은 그대로입니다.
- 자녀 미등록·생일 없음·남의 대기 기록 수정이 `CareServiceException`(500)이었습니다. 각각
  400·400·403 으로 고쳤습니다. 3단계에서 지운 7곳과 같은 뿌리입니다.

### 숫자

- ArchUnit baseline 383 → **364** (도메인 경계 268 → 249)
- `ChildRepository` 를 쓰는 도메인: policy 5곳·facility 1곳 → **0**. health 5곳은 엔티티가 필요해
  남아 있습니다(4b)
- 전체 테스트 **624개, 실패 0**. OpenAPI 스펙은 변화 없음 — 응답 모양을 바꾸지 않았습니다

## 분해 전에 지울 것이 먼저였다 (5a 단계)

거대 서비스를 쪼개려고 `HealthService` 1011줄을 책임별로 나누기 시작했는데, 나누다 보니
**상당 부분이 아무도 부르지 않는 코드**였습니다. 부르는 곳이 없는 코드를 옮기는 건 옮긴 만큼만
일이 늘어납니다.

컨트롤러에서 거꾸로 따라가 도달 가능한지 확인했습니다.

| 지운 것 | 왜 |
|---------|-----|
| `analyzeHealthStatus`, `generateHealthReport` | 파사드에는 있는데 컨트롤러가 부르지 않는다. `healthScore`·`riskLevel` 같은 값을 만들어 내는데 공개된 적이 없다 |
| `getHealthGoals` | 고정 문자열("모든 예방접종 완료")을 돌려준다. 도달 불가 |
| `getHealthChart` | 도달 불가. 성장 곡선은 `GrowthChartService` 가 따로 한다 |
| `checkSystemHealth` | `{status: UP, version: 1.0.0}` 을 하드코딩. **Actuator 의 `/actuator/health` 와 중복**이고 도달 불가 |
| `getHealthRecords`, `getHealthRecordsByDateRange` | 파사드에도 없다 |
| 위 메서드들만 쓰던 private 헬퍼 11개 | `calculateHealthScore`, `determineRiskLevel`, `generateRecommendations`, `calculateVaccineStatus`, `calculateCheckupStatus`, `calculateProgress`, `generateHealthSummary`, `extractChartValue`, `validateChartType`, `validateMonths`, `validatePaginationParams` |
| 상수 3개 | `HEALTH_SCORE_HIGH_THRESHOLD` 등. 점수 계산이 사라지며 함께 쓸 곳이 없어졌다 |

`CareFacilityService` 에서도 같은 것이 나왔습니다. `saveCareFacilitiesFromPublicData`,
`countCareFacilities` 와 그 헬퍼 5개는 **3a 에서 지운 `CareFacilityApiController` 가 쓰던 잔재**였습니다.
입구를 지우면 그 뒤에 남는 코드가 생기는데, 그때 같이 지우지 않으면 "쓰이는 코드" 처럼 보입니다.

### 숫자

| 파일 | 전 | 후 |
|------|-----|-----|
| `HealthService` | 1011줄 | **715줄** |
| `CareFacilityService` | 580줄 | **411줄** |
| `HealthFacade` | 338줄 | **309줄** |

- ArchUnit baseline 364 → **362**
- 전체 테스트 **632개, 실패 0**
- **OpenAPI 스펙 변화 없음** — 공개 API 를 하나도 건드리지 않았습니다. 지운 것은 전부 밖에서
  부를 수 없던 코드입니다

### 남은 분해 (5b)

`HealthService` 715줄은 아직 다섯 가지를 함께 들고 있습니다 — 건강 기록 CRUD, 아이 조회
(연령·성별·특별 요구·이름 검색), 접종·검진 일정, 알림, 통계·추천. 이 중 **아이 조회 4개는
`user` 도메인 일**이라 4a 의 입구로 옮기는 것이 다음 자리입니다.

## 아이 조회를 health 에서 뺐고, 복제가 숨긴 버그가 나왔다 (5b 단계)

`HealthService` 에 아이 조회 네 개가 있었습니다 — 연령 범위·성별·특별 요구·이름 검색.
자녀는 `user` 도메인 일이라 옮기려고 보니, 넷 다 **지울 것**이었습니다.

| 지운 엔드포인트 | 왜 |
|-----------------|-----|
| `GET /health/children/age-range` | `GET /children` 이 `birthDate`·`gender`·`specialNeeds`·`name` 을 모두 주고, 자녀는 보통 1~3명이다. 서버가 그 목록을 걸러 줄 이유가 없다 |
| `GET /health/children/gender` | 같음 |
| `GET /health/children/special-needs` | 같음 |
| `GET /health/children/search` | 같음 |

넷 다 **필수 `userId` 파라미터를 받아서 무시**하고 있었습니다(컨트롤러는 인증 주체의 PK 를 넘깁니다).
남의 id 를 넣어도 자기 자녀가 나오므로 보안 문제는 없지만, 계약이 거짓말을 하고 있었습니다.
프런트는 이 넷을 쓰지 않습니다.

### 복제된 계산이 숨기고 있던 버그

연계 추천(`GET /health/recommendations`)이 **여섯 번째 월령 계산**을 들고 있었는데, 이 하나만
단위가 달랐습니다.

```java
.map(b -> Period.between(b, LocalDate.now()).getYears())   // 연 나이
...
policyRepository.findByChildAge(childAge)                   // targetAgeMin/Max 는 개월
```

정책의 대상 연령은 **개월**입니다(시드: 부모급여(0세) `0~11`, 아동수당 `0~95`, 영유아 건강검진 `0~71`).
그런데 연 나이를 넘기므로 **세 살 아이(36개월)가 "3" 으로 들어가 0~11개월 대상 정책
— 부모급여·첫만남이용권·산후조리비 — 이 추천됐습니다.** 돌 지난 아이 전부가 영향을 받습니다.

테스트로 먼저 확인했습니다.

```
개월로 와야 한다. 3 이면 연 나이를 그대로 넘긴 것이다
expected: 36 but was: 3
```

자녀가 없을 때도 같은 문제였습니다. `.orElse(0)` 이 **0개월**로 바꿔 신생아 정책을 추천했고,
사용자는 그것을 "내 아이 기준 추천" 으로 읽습니다. 이제 월령을 모르면 `childAge: null` 이고
추천 목록은 비어 있으며, 안내 문구가 "아이를 등록하면 …" 으로 바뀝니다.

**이것이 4a 에서 월령 계산을 한 곳으로 모은 이유입니다.** 나머지 다섯 곳을 봐서는 이 하나가
틀렸다는 걸 알 수 없습니다. 복제의 비용은 "고칠 곳이 많다" 가 아니라 **"틀린 곳을 못 찾는다"** 입니다.

### 고치지 않고 적어 둔 것

시설 추천은 연령 기반이 아닙니다. 시설의 `AGE_RANGE_MIN/MAX` 를 **어떤 동기화도 채우지 않아**
대부분 비어 있고, 연령 조건이 비면 전부 일치로 봅니다. 즉 `recommendedFacilities` 는 사실상
"운영 중인 시설 세 곳" 입니다. 단위를 고쳐도 이건 달라지지 않습니다 — 그 값을 채우는 일이
먼저이고, 그때까지 응답 DTO 에 한계를 적어 두었습니다.

### 숫자

- `HealthService` 715 → **688줄** (`ChildMapper` 의존도 함께 빠졌습니다)
- OpenAPI: 232 → **228** 경로
- ArchUnit baseline 362 → **357** (도메인 경계 247 → 242)
- 전체 테스트 **639개, 실패 0**

## HealthService 를 셋으로 나눴다 (5c 단계)

688줄을 읽으며 책임을 세어 보니 네 가지였습니다 — 기록 CRUD·첨부, 통계·알림·추천,
"일정" 조회, 그리고 그 셋이 공유하는 신원 확인. 그중 **"일정" 은 일정이 아니었습니다.**

### `/health/*/schedule` 두 개는 일정이 아니었다

```java
.recommendedAge(null)   // 나이 정보는 별도 계산 필요
.status(isCompleted ? "COMPLETED" : "UPCOMING")   // OVERDUE 는 나올 수 없다
.notes(record.getDescription())                   // description 과 같은 값
```

`HealthRecord` 중 타입이 VACCINATION/CHECKUP 인 것을 읽어 필드 이름만 바꿔 담았습니다.
권장 시기는 항상 `null`, 상태는 "기한 경과" 가 나올 수 없고, 메모는 설명의 복사본입니다.
**같은 데이터를 주는 `GET /health/records/type` 이 이미 있고 프런트는 그것을 씁니다.**

진짜 일정은 다른 곳에 있습니다 — `VaccinationScheduleService`(생년월일 + 표준 접종
일정에서 예정일을 계산, `/children/{id}/vaccinations`)와 `ChildTimelineService`
(`CheckupStandard` 의 권장 시기 구간과 기록을 맞춰 봄, `/children/{id}/timeline`).
이름이 "schedule" 이라서 그쪽이 이미 있는지 확인하지 않고 쓰게 되는 종류의 중복입니다.

함께 지운 것: `ConditionalResponse`(ETag/304 유틸). 유일한 사용처가 이 엔드포인트였고
테스트도 문서도 없었습니다. 조건부 응답이 필요해지면 **측정한 자리에** 다시 넣는 것이 맞습니다.

### 나눈 모양

| 클래스 | 줄 | 하는 일 |
|--------|-----|---------|
| `HealthService` | 367 | 기록 생성·조회·수정·삭제, 첨부 |
| `HealthInsightService` | 168 | 통계·알림·연계 추천 (**아무것도 쓰지 않는다** — 클래스 전체 `readOnly`) |
| `HealthActorResolver` | 76 | 받은 `userId` 가 요청자 본인인지 확인하고 사용자를 꺼낸다 |

기록을 **쓰는** 일과 기록을 읽어 **해석하는** 일은 바뀌는 이유가 다릅니다. 앞쪽은 입력 검증과
트랜잭션이, 뒤쪽은 "무엇을 보여줄지" 가 바뀝니다. 한 클래스에 있으면 어느 쪽을 고쳐도
다른 쪽 테스트를 함께 봐야 합니다.

`HealthActorResolver` 를 따로 둔 이유: 신원 확인이 검증·조회·본인 확인 세 조각으로 흩어져
있었고, 둘로 나누면 양쪽이 그 세 조각을 각자 들고 갑니다. 소유권 검증을 복제하면 한쪽이
조용히 뒤처진다는 것은 자녀 쪽에서 이미 겪었습니다(4a). 합치면서 **쿼리도 하나 줄었습니다** —
전에는 본인 확인에서 한 번, 사용자 조회에서 또 한 번 읽었습니다.

### 위반은 줄지 않았다 (357 → 357)

1a 와 같습니다. `HealthService` 가 들고 있던 policy·facility 리포지토리 참조가
`HealthInsightService` 로 **옮겨 간 것**이고, 사라진 것은 아닙니다. 숫자가 줄려면 그 참조
자체를 포트로 바꿔야 합니다(정책·시설 추천을 각 도메인에 묻는 식).

이 단계의 값은 숫자가 아니라 **거짓 API 두 개가 사라진 것**과, 1000줄짜리 파일이 셋으로
나뉘어 각자 한 가지만 하게 된 것입니다.

### 숫자

- `HealthService` 688 → **367줄** (+ 168 + 76 로 분리)
- OpenAPI: 228 → **226** 경로, 160 → **158** 스키마
- ArchUnit baseline **357 → 357** (위반이 새 클래스로 이동)
- 전체 테스트 **639개, 실패 0**

## 어드민 컨트롤러가 리포지토리를 직접 쓰던 자리 (6단계)

"컨트롤러는 리포지토리를 직접 쓰지 않는다" 위반 **61건이 전부 어드민 컨트롤러**에 있었습니다.
규칙을 맞추려고 코드를 옮기기 전에, 그 안에서 실제로 무엇이 깨지는지부터 봤습니다. 둘 나왔습니다.

### 1. 어드민이 보낸 알림은 발송되지 않았다

알림을 만드는 경로가 넷이었고, 셋은 저장 후 발송까지 합니다.

| 경로 | 저장 | 푸시·메일 발송 |
|------|------|----------------|
| `NotificationCreationService.createAndSend` (예약·접종 리마인더) | O | O (동기) |
| `FacilityVacancyNotifier`, `PolicyDeadlineNotifier` | O | O (`dispatchAsync`) |
| `NotificationService.createNotification` (사용자 API) | O | O (`dispatchAsync`) |
| **`POST /api/admin/notifications`** ("알림 발송") | O | **X** |

컨트롤러가 `notificationRepository.save()` 를 부르고 끝냈습니다. 관리자가 보낸 알림은 **앱
알림함에만 쌓이고 푸시·메일이 나가지 않습니다.** 설명은 "알림 발송" 이고 응답도 201 이라,
보낸 사람은 나갔다고 믿습니다.

테스트가 그대로 말해 줬습니다 — `Wanted but not invoked: dispatchAsync(...)`,
**"Actually, there were zero interactions with this mock"**.

### 2. 같은 조치가 두 결과를 냈다 — 숨김 vs 하드 삭제

| 경로 | 결과 |
|------|------|
| 신고 수락 (`ModerationService.resolve` → `hideTarget`) | **숨김.** `isActive=false`, `status=HIDDEN`. 행이 남아 댓글·좋아요가 가리키는 대상이 유지되고 되돌릴 수 있다 |
| `DELETE /api/admin/community/posts/{id}` | **하드 삭제.** FK 가 전부 `ON DELETE CASCADE` 라 **댓글·좋아요·북마크까지 함께 사라지고** 되돌릴 수 없다 |

같은 의도("이 글은 부적절하다")인데 어느 화면을 썼는지에 따라 결과가 갈립니다. 게다가 이
저장소는 **사용자 탈퇴에서는 반대 원칙을 적어 두었습니다** — "하드 삭제하면 게시글·건강기록 등
참조 데이터가 함께 사라지므로 soft delete 로 처리한다"(`AdminUserController`). 게시글에도 같은
원칙을 적용해 숨김으로 바꿨고, 구현은 `ModerationService.hidePost` 한 곳입니다.

### 고치는 중에 또 하나 — 읽기 전용 트랜잭션이 UPDATE 를 삼켰다

숨김으로 바꿨는데 테스트가 `isActive: expected false but was true` 로 실패했습니다.
`AdminCommunityService` 가 클래스 레벨 `@Transactional(readOnly = true)` 이고 `hide()` 에
표시가 없어서, 읽기 전용 트랜잭션이 먼저 열리고 `ModerationService.hidePost` 의
`@Transactional`(기본 전파 `REQUIRED`)이 **그 트랜잭션에 참여**했습니다. 읽기 전용에서는
Hibernate 가 flush 를 하지 않으므로 **UPDATE 가 조용히 사라집니다** — 응답은 204 인데 숨겨지지
않습니다. 서비스로 옮기면서 새로 만들 수 있는 함정이라 주석으로 적어 두었습니다.

### 옮긴 것

| 컨트롤러 | 새 서비스 |
|----------|-----------|
| `AdminNotificationController` | `AdminNotificationService` (발송은 `NotificationCreationService` 경유) |
| `AdminCommunityController` | `AdminCommunityService` (조치는 `ModerationService` 경유) |
| `AdminHealthController` | `AdminHealthRecordService` |
| `AdminHospitalController` | `AdminHospitalService` |

### 도메인 경계는 거의 줄지 않았다 (242 → 240)

솔직하게 적어 둡니다. 어드민이 health·notification·community 리포지토리를 쓰는 것은 그대로이고,
위반이 컨트롤러에서 서비스로 **옮겨 간 것**입니다. 어드민은 본래 모든 도메인의 데이터를
관리하므로, 이 숫자가 줄려면 각 도메인이 **어드민 조회 입구**를 내줘야 합니다(`ChildDirectory`
처럼). 전체 목록 조회(`findAll`)를 내주는 입구가 네 개 더 생기는 셈이라, 그 값이 비용보다 큰지는
따로 판단할 일입니다.

### 숫자

- ArchUnit baseline 357 → **331**. 컨트롤러→리포지토리 **61 → 37**, 도메인 경계 242 → 240
- 전체 테스트 **643개, 실패 0**
- OpenAPI 경로 수는 그대로(226). `DELETE /api/admin/community/posts/{id}` 의 설명이
  "게시글 삭제" → "게시글 숨김" 으로 바뀌었습니다

## 컨트롤러의 리포지토리 사용이 0 이 됐다 (7단계)

남은 37건을 옮기면서, 6단계와 같은 방식으로 먼저 각 컨트롤러 안을 봤습니다. **둘 나왔습니다.**

### 1. 관리자가 처리한 탈퇴는 개인정보를 파기하지 않았다

같은 "탈퇴 처리" 에 두 구현이 있었습니다.

| 경로 | 결과 |
|------|------|
| `DELETE /users/account` (본인) | 이름·이메일·전화·주소·프로필·소셜 ID·좌표를 **지우거나 익명화** + 비활성 + `deletedAt` |
| `DELETE /api/admin/users/{id}` (관리자, "사용자 탈퇴 처리") | **`deletedAt`·`isActive` 만.** 개인정보는 그대로 남는다 |

이용자가 고객센터로 탈퇴를 요청하면 운영자가 후자를 누릅니다. 그 경우 이름과 이메일이 계속
남아 있으므로 **"파기했다" 고 말할 수 없습니다.**

```
[이메일]
Expecting actual: "d14eb045@example.com"
not to be equal to: "d14eb045@example.com"
```

"무엇을 지우는가" 는 그 테이블의 규칙이라 `User.withdraw()` 로 엔티티에 올렸고, 본인 탈퇴와
관리자 탈퇴가 **같은 메서드**를 씁니다. `userId`(가입 시 발급한 코드)는 남깁니다 — 게시글·알림이
그 값으로 작성자를 가리키므로 지우면 참조가 끊깁니다.

### 2. 비로그인 클릭은 한 건도 집계되지 않았다

`BenefitLinkController` 는 비로그인 클릭을 집계하도록 쓰여 있었습니다 — 인증 실패를 삼키고
`null` 로 집계합니다. 그런데 **필터가 먼저 401 을 돌려주고 있었습니다.**

```java
.requestMatchers("/policies/*").permitAll()   // 한 세그먼트만 잡는다
// → /policies/{id}/apply 는 anyRequest().authenticated() 에 걸린다
```

정책 상세는 공개이고 프런트가 그 화면에 "신청하기" 를 띄우므로, **로그인하지 않은 방문자는 그
버튼에서 401 을 만났습니다.** 이 전환율은 문서가 "서비스가 실제로 돈을 찾아줬는지 증명하는 유일한
지표" 라고 적어 둔 값인데, 비로그인 클릭은 집계되지 않았습니다.

`/notifications/{id}/open` 도 같은 모양이었습니다(`/notifications/**` authenticated). 푸시·메일
링크를 눌렀을 때 로그인이 만료돼 있으면 딥링크가 통째로 실패합니다. 응답은 쿼리 파라미터로 만든
딥링크로의 302 뿐이고 알림 내용을 돌려주지 않으므로 둘 다 공개로 바꿨습니다.
(알림 ID 의 존재 여부가 404 로 드러나는 것은 받아들였습니다 — 내용·수신자는 알 수 없습니다.)

세그먼트 와일드카드 범위를 잘못 읽어 생긴 문제는 이 저장소에서 세 번째입니다
(`/health/hospitals/likes`, `/community/posts/liked`, 그리고 이번 둘).

### 함께 고친 것

- 온라인 신청 경로가 없는 정책이 `CareServiceException`(**500**)이었습니다. 정상적인 데이터
  상태이므로 **404** 로 바꿨습니다. 잘못된 스킴이 저장된 경우는 우리 데이터가 틀린 것이라
  서버 오류로 남깁니다.

### 옮긴 것

| 컨트롤러 | 새/기존 서비스 |
|----------|----------------|
| `AdminDashboardController` | `AdminDashboardService` (user·health·policy 집계) |
| `AdminUserController` | `AdminUserService` (탈퇴는 `User.withdraw()`) |
| `AdminPolicyVerificationController` | `PolicyVerificationService` |
| `AdminPolicyController` | 기존 `PolicyAdminService` 에 list·detail 추가 |
| `NotificationLinkController` | `NotificationLinkService` |
| `BenefitLinkController` | `BenefitLinkService` |

### 숫자

- **컨트롤러→리포지토리 37 → 0.** 이 규칙은 이제 baseline 이 비었습니다
- ArchUnit baseline 331 → **291** (도메인 경계 240 → 237)
- 전체 테스트 **647개, 실패 0**
- OpenAPI 경로·스키마 수 변화 없음(226 / 158)

## 기반 코드가 사용자 도메인을 알던 자리 (8단계)

"core 기반 패키지는 domain 을 의존하지 않는다" 위반 50건은 **전부 인증·인가 기반 코드**였습니다.
다섯 덩어리였고, 각각 원인이 달랐습니다.

| 어디 | 무엇을 알고 있었나 | 어떻게 끊었나 |
|------|---------------------|---------------|
| `CurrentUserFacade` (15) | `User`, `UserRepository` | **이 클래스가 곧 사용자 도메인의 입구**다. `domain/user/app` 으로 옮겼다 |
| `KakaoUtil` (11) | `KakaoOAuthToken`, `KakaoProfile` … | 카카오 **응답 형식**이 우리 API 응답 패키지(`user/dto/response`)에 있었다. 클라이언트와 DTO 6개를 `external/kakao` 로 옮겼다 |
| 전역 예외 핸들러 (10) | `ConsentGuard` | `ConsentRequiredException` 이 **서비스 안의 중첩 클래스**여서, 예외를 가리키려면 서비스를 import 해야 했다 |
| `CustomUserDetailsService` (8) | `User`, `UserRepository` | `domain/user/security` 로 옮기고, `SecurityConfig` 는 스프링의 `UserDetailsService` **인터페이스**로 받는다 |
| `JwtAuthenticationFilter` (6) | `JwtService` | 필터는 토큰 검증만 필요한데 그 서비스는 로그인 응답 DTO 까지 다룬다. `AccessTokenVerifier` 포트로 필요한 만큼만 끊었다 |

### 옮기는 방향이 중요했다

세 건은 **core 에서 도메인으로** 옮겼습니다(`CurrentUserFacade`, `CustomUserDetailsService`,
카카오 DTO). 나머지 둘은 **반대로** 핸들러·필터가 도메인을 보지 않도록 경계를 세웠습니다
(`core/exception` 의 예외, `core/security` 의 포트).

기준은 "누가 그 규칙의 주인인가" 였습니다. 자격 증명으로 사용자를 찾는 일과 현재 사용자를
꺼내는 일은 사용자 도메인의 규칙입니다. 반대로 토큰 서명 검증과 예외 → HTTP 상태 변환은
기반 코드의 일이고, 그쪽이 도메인 타입을 알 필요가 없습니다.

### 규칙도 한 줄 고쳤다

`CurrentUserFacade` 가 도메인으로 들어오자 "도메인은 `SecurityContextHolder` 를 직접 쓰지
않는다" 에 걸렸습니다 — 그 클래스의 존재 이유가 바로 그 접근을 혼자 하는 것인데도요.
규칙의 `because` 가 이미 "현재 사용자는 CurrentUserFacade 로만 얻는다" 라고 적고 있으므로
**파사드 자신만 예외**로 두었습니다. 남은 1건(`CommunityService` 가 직접 꺼내는 곳)은 그대로
추적합니다.

> 규칙 문구를 고치면 ArchUnit 이 새 키로 baseline 을 만들고 **옛 파일은 고아로 남습니다.**
> 자동으로 지워지지 않아 손으로 정리했습니다(`stored.rules` 의 줄 + 해당 파일).

### 카카오 DTO 가 잘못된 자리에 있었던 것이 실제 문제였다

`KakaoProfile`·`KakaoAccount`·`KakaoProperties`·`KakaoProfileInfo`·`KakaoOAuthToken` 은
**카카오가 주는 JSON 모양**입니다(필드명이 `connected_at`, `thumbnail_image_url` 처럼 snake_case
인 것이 그 증거). 그것이 `domain/user/dto/response` — 우리가 **프런트에 주는** 응답을 모아 둔
패키지 — 에 섞여 있었습니다. 카카오가 응답을 바꾸면 우리 API 응답 패키지가 바뀌는 셈입니다.

### 숫자

- **core 기반 → 도메인 참조 50 → 0**
- ArchUnit baseline 291 → **241** (고아 baseline 1개 정리 포함)
- 남은 241건 중 **237건이 도메인 경계** 한 규칙입니다

## 남은 237건을 0 으로 만들지 않기로 했다

> **9단계에서 이 판단을 바꿨습니다.** 아래는 그때의 근거로 남겨 둡니다. 엔티티 연관 23개는 여전히 그대로입니다.
> 바뀐 것은 "어드민 조회 87건도 그대로 둔다" 부분입니다. 이유는 [9단계](#경계를-0-으로-만들었다-9단계)에 있습니다.

여덟 단계로 489 → 241 까지 왔고, 남은 241건 중 **237건이 "다른 도메인의 리포지토리를 직접 쓰지
않는다" 한 규칙**입니다. 이 숫자를 0 으로 만드는 일은 다른 단계들과 성격이 다릅니다. 그래서
무엇이 남았는지 먼저 쪼개 봤습니다.

### 방향별 분포

| 방향 | 건수 | 성격 |
|------|------|------|
| admin → facility·policy·user·health | 87 | 어드민 화면의 **조회**(목록·상세) |
| notification → user | 29 | 알림을 사용자에게 **붙이기 위한** 엔티티 참조 |
| health → user | 27 | 같음 (건강기록·첨부) |
| community → user | 14 | 같음 (게시글·댓글 작성자) |
| policy → user | 13 | 배치가 대상자를 훑는다 |
| 나머지 (health→policy, chatbot→facility 등) | 67 | 추천·조회 조합 |

### 왜 0 이 되지 않는가

엔티티 쪽을 세어 보면 답이 나옵니다.

```
23개 엔티티가 @ManyToOne User 를 들고 있다
```

`Notification.user`, `HealthRecord.user`, `Post.author`, `Review.user` … 전부 **DB 외래키**입니다.
JPA 로 그 외래키를 채우려면 `User` 엔티티가 필요하고, 엔티티를 얻으려면 `UserRepository` 가
필요합니다. 그래서 이 위반은 "정리하지 않은 코드" 가 아니라 **도메인 간 외래키를 JPA 연관으로
표현한 결과**입니다.

0 으로 만들려면 그 23개를 `Long userId` 로 바꿔야 합니다(4a 에서 `FacilityWaitlist.child` 를
그렇게 바꿨습니다 — 읽는 곳이 없어서 값이 있었습니다). 하지만 나머지는 **읽습니다.**
알림 응답은 `notification.getUser().getUserId()` 를, 게시글 응답은 작성자 이름을 씁니다.
연관을 끊으면 그 자리마다 조회가 한 번씩 더 생기고, 목록 화면에서는 N+1 이 됩니다.
지금은 `join fetch` 와 배치 로딩으로 막고 있는 것들입니다.

### 그래서 어디까지 하고 멈추는가

| 판단 | 근거 |
|------|------|
| **엔티티 연관 23개는 그대로 둔다** | 외래키가 있는 쪽이 사실이고, 끊으면 N+1 을 새로 만든다. 읽지 않는 연관이 발견되면 그때 개별로 바꾼다(4a 가 그 예다) |
| **어드민 조회 87건도 그대로 둔다** | 포트 4~5개를 만들어 `findAll` 을 중계하는 일인데, 어드민은 본래 전 도메인을 보는 화면이라 그 포트가 막는 사고가 없다. 6단계에서 서비스로 내려 트랜잭션 경계는 이미 제자리다 |
| **쓰기는 계속 입구로 모은다** | 4a(`ChildDirectory`)·6단계(`ModerationService.hidePost`)·#149(디스패처 한 곳)처럼, **같은 일을 두 방식으로 하는 것**만 고친다 |

### 이 규칙을 왜 남겨 두는가

숫자를 0 으로 만들지 않더라도 baseline 은 계속 값을 합니다. **새 위반을 막기** 때문입니다 —
새 도메인이 남의 리포지토리를 주입하면 237 이 238 이 되고 빌드가 실패합니다. 지금 237 은
"고쳐야 할 목록" 이 아니라 **"여기까지는 알고 있다" 는 선**입니다.

### 여덟 단계에서 실제로 나온 것

숫자보다 이쪽이 중요합니다. 규칙을 맞추려고 코드를 옮기기 전에 **그 안을 먼저 읽은 것**이
값을 했습니다.

| 단계 | 찾은 것 |
|------|---------|
| 2 | "찾을 수 없습니다" 34곳이 **500** 이었다 (404 여야 한다) |
| 3a | 중복·거짓 엔드포인트 7개. 알림 설정은 **저장하지 않고** 받은 값을 돌려줬다 |
| 4a | 소유권 검증 3벌의 답이 **404·403·500** 으로 갈렸다. 403 은 자녀의 존재를 알려줬다 |
| 5b | 월령 계산 6벌 중 하나만 단위가 달라 **돌 지난 아이 전부에게 신생아 정책이 추천**됐다 |
| 5c | "일정" 이라는 API 두 개가 일정이 아니었다(권장 시기 항상 `null`) |
| 6 | 어드민 "알림 발송" 이 **발송하지 않았다**. 게시글 조치가 숨김/하드삭제로 갈렸다 |
| 7 | 관리자 탈퇴가 **개인정보를 남겼다**. 비로그인 전환 클릭이 **한 건도 집계되지 않았다** |
| 8 | 카카오 와이어 포맷이 우리 API 응답 패키지에 있었다 |
| (후속) | **탈퇴한 계정에 알림이 계속 발송됐다** (#149) |

## 경계를 0 으로 만들었다 (9단계)

8단계까지는 "남의 리포지토리 참조" 를 그대로 두기로 했습니다(위 절). 이번에는 그 판단을 바꾸고,
같은 김에 구조 리뷰에서 나온 경계 문제를 함께 정리했습니다.

### 1. 다른 도메인의 리포지토리 → 그 도메인의 `*Store`

데이터를 가진 도메인의 `app` 패키지에 `UserStore`·`PolicyStore`·`CareFacilityBookingStore` 등 11개를 두고,
다른 도메인은 이것만 씁니다. **다른 도메인이 실제로 쓰는 연산만** 엽니다.

판단을 바꾼 이유:

- 위 절의 걱정(N+1)은 **엔티티 연관을 끊을 때** 생깁니다. 이번에는 연관을 건드리지 않았습니다. `*Store` 는 같은
  엔티티를 돌려주므로 `join fetch`·배치 로딩은 그대로 동작합니다.
- "포트가 막는 사고가 없다" 는 지금은 맞습니다. 하지만 소프트 삭제·소유권 같은 규칙을 **나중에 더할 자리가 한 곳**이
  됩니다. 235건이 흩어져 있으면 그 규칙을 더할 때 235곳을 찾아야 합니다.
- baseline 이 0 이 되면 규칙이 **예외 목록 없이** 적용됩니다. 새 코드가 "baseline 에 비슷한 게 있으니 괜찮겠지" 라고
  흉내 낼 여지가 없어집니다.

비용은 위임만 하는 메서드 약 400줄입니다. 위임만 한다는 사실을 각 클래스 주석에 적어 두었습니다.

### 2. user 가 다른 도메인을 알던 역방향을 끊었다

| 전 | 후 |
|----|----|
| `User` 엔티티가 `Post`·`HealthRecord`·`Review`·`Notification` 컬렉션을 들고 있었다(**읽는 곳 없음**) | 지웠다 |
| `PrivacyService`(내 데이터 열람)가 `PostRepository`·`HealthRecordRepository` 로 건수를 셌다 | user 가 `UserContentCounter` 인터페이스를 내놓고 health·community 가 구현한다 |
| 아이 등록·수정 API 와 서비스가 health 에 있었다(엔티티는 user) — 4b 단계 | `user/controller/ChildController` 로 옮겼다. 접종 일정 생성은 `ChildRegisteredEvent` 를 health 가 받아 같은 트랜잭션에서 처리한다 |

user ↔ health·community·facility·notification 순환이 사라져 **도메인 순환 금지** 규칙을 baseline 없이 걸었습니다.
접종·성장·타임라인 API 는 health 의 `ChildHealthController` 로 남았고, URL 은 그대로입니다.

### 3. external 은 클라이언트만, 적재는 sync 로

`external/publicdata/sync`(도메인 엔티티에 upsert)와 `FacilityGeocodingService` 가 `external` 에 있어서
`external → domain` 이었고, 어드민 동기화 API 때문에 `domain → external.sync` 이기도 했습니다(순환).
적재 코드와 그 어드민 API 를 `com.carecode.sync` 로 옮겼고, 개발용 샘플 데이터 API 는 `devtools` 로 옮겼습니다.

동기화 **실행 기록**(`SyncRun`·`SyncFreshnessService`)은 시설·병원 통계가 "마지막 갱신 시각" 으로 읽기 때문에
`core/ops/sync` 에 남겼습니다. `SyncResult` 를 아는 `SyncRunTracker` 만 `sync` 로 갔습니다
(처음엔 통째로 옮겼다가, 새로 건 "domain 은 조합 계층을 모른다" 규칙이 바로 잡아냈습니다).

### 4. core 에 있던 도메인 코드

- 도메인별 예외 10개(`UserNotFound`·`PolicyNotFound`·`Hospital*` 등)를 각 도메인 `exception` 패키지로 옮겼습니다.
  전역 핸들러에 그중 셋의 전용 처리기가 있었는데, `ErrorCode` 가 이미 404 를 들고 있어 `CareCodeException`
  처리와 응답이 같았습니다. 지웠습니다. `ConsentRequiredException` 은 문자열만 들고 있어 core 에 둡니다.
- `core/analytics`(엔티티·리포지토리·서비스)는 기능 도메인이라 `domain/analytics` 로 옮겼습니다.

### Facade 를 어디까지 쓰는가

리뷰에서 "Facade 가 있는데 서비스를 직접 부르는 컨트롤러" 가 많다는 지적이 나왔습니다. 전부 Facade 를 거치게 하면
서비스 하나만 쓰는 컨트롤러마다 넘기기만 하는 메서드가 생깁니다. 그래서 코드를 바꾸지 않고 기준을 정했습니다.
**여러 서비스를 묶을 때만 `app/*Facade` 를 둔다. 서비스 하나면 컨트롤러가 직접 부른다.**

### 곁에서 드러난 것

`build.gradle` 의 클래스별 커버리지 규칙(60%)이 `core.security.CurrentUserFacade` 를 가리키고 있었습니다.
8단계에서 `domain.user.app` 으로 옮긴 뒤로 **이 클래스는 검사되지 않고 있었습니다.** 경로를 고쳤고 기준을 넘습니다.

### 숫자

| | 전 | 후 |
|--|--|--|
| baseline 위반 | 238 | **0** |
| 규칙 | 9 | 12 |
| 테스트 | 686 | 689 (새 규칙 3) |

## 다음 단계

| 단계 | 내용 | 효과 |
|------|------|------|
| ~~1a. core 정리~~ | ~~조합 계층 분리, core 의 도메인 코드 이동~~ | **완료** — core 에 컨트롤러 0 |
| ~~1b. 이름 통일~~ | ~~`careFacility`→`facility`, 문서의 `facade`↔코드 `app`~~ | **완료** — 489 → 391 |
| ~~2. 예외 한 체계~~ | ~~"찾을 수 없습니다" 34곳을 `ResourceNotFoundException` 으로~~ | **완료** — 500 → 404 |
| ~~3a. 중복 입구 제거~~ | ~~같은 일을 하는 엔드포인트 7개 삭제~~ | **완료** — 391 → 383 |
| ~~3b. `Map` 응답 → DTO~~ | ~~남은 17곳~~ | **완료** — 스펙 스키마 134 → 158 |
| ~~4a. 자녀 조회 입구~~ | ~~policy·facility 가 `ChildRepository` 를 직접 쓰고 소유권 검증이 3중~~ | **완료** — 383 → 364, 404 로 통일 |
| ~~4b. Child 를 제 자리로~~ | ~~`ChildService` 가 `health` 에 있다~~ | **완료** (9단계) — user 로 이동, 접종 일정은 이벤트 |
| ~~5a. 도달 불가 코드 제거~~ | ~~HealthService 1011줄, CareFacilityService 580줄~~ | **완료** — 715줄·411줄 |
| ~~5b. 아이 조회를 health 에서 뺀다~~ | ~~`/health/children/*` 4개가 `/children` 과 중복~~ | **완료** — 362 → 357, 단위 버그 발견 |
| ~~5c. 남은 책임 분리~~ | ~~HealthService 688줄~~ | **완료** — 367줄 + 168줄 + 76줄 |
| ~~6. 어드민 컨트롤러의 리포지토리 사용~~ | ~~61건 전부가 어드민 컨트롤러에 있었다~~ | **완료** — 61 → 37, 버그 둘 |
| ~~7. 식별 로직을 user 로~~ | ~~`HealthActorResolver` 가 health 의 마지막 `UserRepository` 사용처다~~ | **완료** (9단계) — `UserStore` 경유 |
| ~~7. 남은 컨트롤러 6개~~ | ~~대시보드·사용자·정책·검증·링크 2개~~ | **완료** — 37 → **0**, 버그 둘 |
| ~~8. core 기반의 도메인 참조~~ | ~~인증·인가 기반 코드가 user 도메인을 알고 있었다~~ | **완료** — 50 → **0** |
| ~~9. 도메인 경계~~ | ~~남의 리포지토리 235건, 역방향 의존, external·core 의 도메인 코드~~ | **완료** — 238 → **0**, 규칙 3개 추가 |
