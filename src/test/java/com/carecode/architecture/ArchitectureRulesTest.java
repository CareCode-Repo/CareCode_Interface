package com.carecode.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.freeze.FreezingArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * 구조 규칙을 테스트로 고정한다.
 *
 * <p>같은 일을 여러 방식으로 하는 코드(예외 체계, 소유권 검증, 다른 도메인 리포지토리 직접 사용 등)가
 * 다시 섞이지 않게 한다. 기존 위반은 baseline 으로 묶어({@link FreezingArchRule}) 새 위반만 빌드를 실패시킨다.
 *
 * <p>baseline 은 {@code archunit-baseline/} 에 텍스트로 저장되며 함께 커밋한다.
 */
@DisplayName("구조 규칙")
class ArchitectureRulesTest {

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.carecode");
    }

    /**
     * core 는 공통 기반이다. 도메인도, 외부 연동도, 조합 계층(sync·batch·devtools)도 몰라야 한다.
     *
     * <p>여러 도메인을 묶는 코드(공공데이터 동기화·배치·샘플 데이터)는 core 가 아니라 각각
     * {@code sync}·{@code batch}·{@code devtools} 에 둔다.
     */
    @Test
    @DisplayName("core 는 domain·external·조합 계층을 의존하지 않는다")
    void coreDependsOnNothingAbove() {
        check(noClasses()
                .that().resideInAPackage("com.carecode.core..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.carecode.domain..",
                        "com.carecode.external..",
                        "com.carecode.sync..",
                        "com.carecode.batch..",
                        "com.carecode.devtools..")
                .because("기반 코드가 특정 도메인이나 연동을 알면 그쪽의 일부지, 공통이 아니다"));
    }

    /** external 은 외부 API 클라이언트다. 받은 데이터를 도메인에 적재하는 일은 sync 가 한다. */
    @Test
    @DisplayName("external 은 domain·조합 계층을 의존하지 않는다")
    void externalIsPureAdapter() {
        check(noClasses()
                .that().resideInAPackage("com.carecode.external..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.carecode.domain..",
                        "com.carecode.sync..",
                        "com.carecode.batch..",
                        "com.carecode.devtools..")
                .because("연동 코드가 도메인 테이블을 알면 API 응답 형식과 저장 규칙이 한 클래스에 섞인다"));
    }

    /** 조합 계층은 도메인 위에 있다. 도메인이 조합 계층을 부르면 호출 방향이 뒤집힌다. */
    @Test
    @DisplayName("domain 은 조합 계층(sync·batch·devtools)을 의존하지 않는다")
    void domainDoesNotDependOnCompositionLayers() {
        check(noClasses()
                .that().resideInAPackage("com.carecode.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.carecode.sync..",
                        "com.carecode.batch..",
                        "com.carecode.devtools..")
                .because("동기화·배치·개발용 코드는 도메인을 조합하는 쪽이지, 도메인이 기대는 쪽이 아니다"));
    }

    /**
     * 도메인 사이에 순환이 없어야 한다. 특히 user 는 모두가 기대는 쪽이라 다른 도메인을 알면 안 된다.
     * 반대 방향이 필요하면 user 가 인터페이스(예: {@code UserContentCounter})나 이벤트
     * (예: {@code ChildRegisteredEvent})를 내놓고 다른 도메인이 구현·구독한다.
     */
    @Test
    @DisplayName("도메인 사이에 순환 의존이 없다")
    void domainsAreFreeOfCycles() {
        check(slices().matching("com.carecode.domain.(*)..")
                .should().beFreeOfCycles()
                .because("순환이 있으면 어느 도메인도 따로 바꾸거나 떼어 낼 수 없다"));
    }

    /** core 에 API 가 있으면 "이 기능은 어느 도메인인가" 에 답할 수 없다. */
    @Test
    @DisplayName("core 에는 컨트롤러가 없다")
    void noControllersInCore() {
        check(noClasses()
                .that().resideInAPackage("com.carecode.core..")
                .should().beAnnotatedWith("org.springframework.web.bind.annotation.RestController")
                .orShould().beAnnotatedWith("org.springframework.stereotype.Controller")
                .because("API 는 도메인 패키지에 둔다. core 에 있으면 소속을 알 수 없다"));
    }

    /**
     * 남의 테이블을 직접 읽으면 그쪽 규칙(소유권·소프트 삭제 등)을 건너뛰게 된다.
     * 다른 도메인의 데이터는 그 도메인의 {@code app} 패키지(예: {@code UserStore}, {@code ChildDirectory})로만 받는다.
     */
    @Test
    @DisplayName("다른 도메인의 리포지토리를 직접 쓰지 않는다")
    void noCrossDomainRepositoryAccess() {
        check(classes()
                .that().resideInAPackage("com.carecode.domain..")
                .should(DomainBoundaryConditions.notAccessRepositoriesOfOtherDomains())
                .because("남의 도메인 테이블을 직접 읽으면 그 도메인이 지키는 규칙(소유권 검증 등)을 건너뛴다"));
    }

    /** 컨트롤러가 리포지토리를 직접 쓰면 검증·트랜잭션 경계가 컨트롤러로 흘러 들어온다. */
    @Test
    @DisplayName("컨트롤러는 리포지토리를 직접 쓰지 않는다")
    void controllersDoNotUseRepositories() {
        check(noClasses()
                .that().haveSimpleNameEndingWith("Controller")
                .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository")
                .because("검증과 트랜잭션 경계는 서비스에 둔다"));
    }

    /** 엔티티가 요청·응답 모양을 알면 API 를 바꿀 때마다 테이블 매핑이 흔들린다. */
    @Test
    @DisplayName("엔티티는 DTO·컨트롤러를 의존하지 않는다")
    void entitiesDoNotDependOnWebLayer() {
        check(noClasses()
                .that().resideInAPackage("..entity..")
                .should().dependOnClassesThat().resideInAnyPackage("..dto..", "..controller..")
                .because("API 모양이 바뀔 때 테이블 매핑이 함께 흔들리면 안 된다"));
    }

    /** 서비스가 컨트롤러를 알면 호출 방향이 뒤집힌다. */
    @Test
    @DisplayName("서비스·리포지토리는 컨트롤러를 의존하지 않는다")
    void innerLayersDoNotDependOnControllers() {
        check(noClasses()
                .that().resideInAnyPackage("..service..", "..repository..")
                .should().dependOnClassesThat().resideInAPackage("..controller..")
                .because("호출 방향은 컨트롤러 → 서비스 → 리포지토리 한 쪽이다"));
    }

    /**
     * 현재 사용자를 꺼내는 방법이 하나여야 한다. {@code SecurityContextHolder} 를 도메인에서 직접 열면
     * principal 모양이 바뀔 때마다(실제로 이메일 문자열 principal 때문에 시설 API 전체가 500 이었다)
     * 고쳐야 할 곳이 흩어진다.
     */
    @Test
    @DisplayName("도메인은 SecurityContextHolder 를 직접 쓰지 않는다")
    void domainsUseCurrentUserFacade() {
        check(noClasses()
                .that().resideInAPackage("com.carecode.domain..")
                // 파사드 자신은 예외다. 이 규칙의 목적이 "모든 접근을 한 클래스로 모으는 것" 이고,
                // 그 한 클래스가 바로 여기다.
                .and().doNotHaveFullyQualifiedName("com.carecode.domain.user.app.CurrentUserFacade")
                .should().dependOnClassesThat()
                .haveFullyQualifiedName("org.springframework.security.core.context.SecurityContextHolder")
                .because("현재 사용자는 CurrentUserFacade 로만 얻는다"));
    }

    /** 매퍼는 변환만 한다. DB 를 읽기 시작하면 변환 한 번에 쿼리가 몇 개 나가는지 알 수 없다. */
    @Test
    @DisplayName("매퍼는 리포지토리를 쓰지 않는다")
    void mappersDoNotQuery() {
        check(noClasses()
                .that().haveSimpleNameEndingWith("Mapper")
                .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository")
                .because("변환 한 번에 쿼리가 숨어 들면 N+1 을 추적할 수 없다"));
    }

    /** 도메인 패키지 이름은 소문자 한 단어로 둔다. */
    @Test
    @DisplayName("도메인 패키지 이름은 소문자다")
    void domainPackagesAreLowerCase() {
        check(classes()
                .that().resideInAPackage("com.carecode.domain..")
                .should(DomainBoundaryConditions.resideInLowerCaseDomainPackage())
                .because("한 군데만 다른 규칙이면 새로 들어온 사람이 둘 다 흉내 낸다"));
    }

    /**
     * 지금 있는 위반은 baseline 으로 묶고 새 위반만 실패시킨다.
     * baseline 이 줄어드는 것이 진척도다.
     */
    private static void check(ArchRule rule) {
        FreezingArchRule.freeze(rule).check(classes);
    }
}
