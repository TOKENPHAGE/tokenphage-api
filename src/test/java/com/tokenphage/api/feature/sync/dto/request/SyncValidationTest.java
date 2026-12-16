package com.tokenphage.api.feature.sync.dto.request;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SyncRequest / TokenRecordRequest의 Bean Validation 제약을 Validator로 직접 검증한다.
 * <p>
 * Spring 컨텍스트나 DB/Redis를 띄우지 않는 순수 단위 테스트 — 메모리 DTO만 사용한다.
 */
@DisplayName("Sync 요청 DTO Bean Validation")
class SyncValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    private static final String VALID_UUID = "550e8400-e29b-41d4-a716-446655440000";

    // 한계값은 DTO 가 단일 출처다. 여기서 복제하면 애너테이션이 바뀌어도 테스트가 못 잡는다.
    // DDL 과의 대조는 SchemaConstraintConsistencyTest 가 담당한다.
    private static final int MODEL_MAX_LENGTH = TokenRecordRequest.MODEL_MAX_LENGTH;
    private static final long TOKEN_MAX = TokenRecordRequest.TOKEN_MAX;
    private static final int MAX_RECORDS = SyncRequest.MAX_RECORDS;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private TokenRecordRequest validRecord() {
        return new TokenRecordRequest("2026-06-11", "claude-opus-4", 1, 1, 0, 0);
    }

    /** 유효한 레코드 n건. 개수 제약만 검증하도록 각 레코드 자체는 위반이 없게 만든다. */
    private static List<TokenRecordRequest> records(int n) {
        return java.util.stream.IntStream.range(0, n)
                .mapToObj(i -> new TokenRecordRequest("2026-06-11", "claude-opus-4", 1, 1, 0, 0))
                .toList();
    }

    private static boolean hasViolationOn(Set<? extends ConstraintViolation<?>> violations, String field) {
        return violations.stream().anyMatch(v -> v.getPropertyPath().toString().equals(field));
    }

    @Nested
    @DisplayName("SyncRequest")
    class SyncReq {

        @Test
        @DisplayName("정상 요청 → 위반 없음")
        void 동기화요청_정상_위반없음() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, List.of(validRecord()));

            // when
            var violations = validator.validate(req);

            // then
            assertThat(violations).isEmpty();
        }

        @ParameterizedTest(name = "deviceId=\"{0}\" → 거부")
        @DisplayName("deviceId가 blank/비UUID/null → deviceId 위반")
        @NullSource
        @ValueSource(strings = {"", "   ", "not-a-uuid", "550e8400"})
        void 동기화요청_deviceId무효_위반발생(String deviceId) {
            // given
            SyncRequest req = new SyncRequest(deviceId, List.of(validRecord()));

            // when
            var violations = validator.validate(req);

            // then
            assertThat(hasViolationOn(violations, "deviceId")).isTrue();
        }

        @Test
        @DisplayName("records=null → records 위반")
        void 동기화요청_records널_위반발생() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, null);

            // when
            var violations = validator.validate(req);

            // then
            assertThat(hasViolationOn(violations, "records")).isTrue();
        }

        @Test
        @DisplayName("records 비어있음 → records 위반")
        void 동기화요청_records비어있음_위반발생() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, List.of());

            // when
            var violations = validator.validate(req);

            // then
            assertThat(hasViolationOn(violations, "records")).isTrue();
        }

        @Test
        @DisplayName("records 내부 레코드가 무효 → 중첩 검증(@Valid) 전파")
        void 동기화요청_중첩레코드무효_위반전파() {
            // given
            TokenRecordRequest bad = new TokenRecordRequest("2026/06/11", "m", -1, 0, 0, 0);
            SyncRequest req = new SyncRequest(VALID_UUID, List.of(bad));

            // when
            var violations = validator.validate(req);

            // then
            assertThat(violations).isNotEmpty();
        }

        @Test
        @DisplayName("records가 상한(10,000건)이면 위반 없음 - 경계")
        void 동기화요청_records상한_위반없음() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, records(MAX_RECORDS));

            // when
            var violations = validator.validate(req);

            // then
            assertThat(hasViolationOn(violations, "records")).isFalse();
        }

        @Test
        @DisplayName("records가 상한을 1건 넘으면 records 위반 - 무제한 역직렬화로 인한 OOM 차단")
        void 동기화요청_records상한초과_위반발생() {
            // given: 상한이 없으면 Jackson 이 수백만 건을 전부 힙에 올린다
            SyncRequest req = new SyncRequest(VALID_UUID, records(MAX_RECORDS + 1));

            // when
            var violations = validator.validate(req);

            // then
            assertThat(hasViolationOn(violations, "records")).isTrue();
        }
    }

    @Nested
    @DisplayName("SyncRequest - runtimes 칸")
    class SyncReqRuntimes {

        private RuntimeRecordRequest validRuntime() {
            return new RuntimeRecordRequest("2026-10-09", "claude", "claude-opus-4-1", 7_200_000L);
        }

        /** 유효한 실행시간 n건. 개수 제약만 검증하도록 각 항목 자체는 위반이 없게 만든다. */
        private List<RuntimeRecordRequest> runtimes(int n) {
            return java.util.stream.IntStream.range(0, n).mapToObj(i -> validRuntime()).toList();
        }

        @Test
        @DisplayName("records와 runtimes가 함께 있음(2026.10.1) → 위반 없음")
        void 동기화요청_records와runtimes함께_위반없음() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, List.of(validRecord()), List.of(validRuntime()), null);

            // when
            var violations = validator.validate(req);

            // then
            assertThat(violations).isEmpty();
        }

        @Test
        @DisplayName("records 없이 runtimes만 있어도 위반 없음")
        void 동기화요청_runtimes만있음_위반없음() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, List.of(), List.of(validRuntime()), null);

            // when
            var violations = validator.validate(req);

            // then
            assertThat(violations).isEmpty();
        }

        @Test
        @DisplayName("records와 runtimes가 둘 다 비면 records 위반 - 옛 요청과 같은 경로")
        void 동기화요청_records와runtimes둘다빔_records위반발생() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, List.of(), List.of(), null);

            // when
            var violations = validator.validate(req);

            // then
            assertThat(hasViolationOn(violations, "records")).isTrue();
        }

        @Test
        @DisplayName("runtimes가 상한(10,000건)이면 위반 없음 - 경계")
        void 동기화요청_runtimes상한_위반없음() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, List.of(validRecord()), runtimes(MAX_RECORDS), null);

            // when
            var violations = validator.validate(req);

            // then
            assertThat(hasViolationOn(violations, "runtimes")).isFalse();
        }

        @Test
        @DisplayName("runtimes가 상한을 1건 넘으면 runtimes 위반")
        void 동기화요청_runtimes상한초과_위반발생() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, List.of(validRecord()), runtimes(MAX_RECORDS + 1), null);

            // when
            var violations = validator.validate(req);

            // then
            assertThat(hasViolationOn(violations, "runtimes")).isTrue();
        }
    }

    @Nested
    @DisplayName("SyncRequest - sources 칸")
    class SyncReqSources {

        private static final int MAX_SOURCES = SyncRequest.MAX_SOURCES;

        /** 항목 n건. 개수 제약은 항목을 거르기 전 길이에 걸리므로 내용이 잘못된 항목도 섞는다. */
        private List<SyncSourceRequest> sources(int n) {
            return java.util.stream.IntStream.range(0, n)
                    .mapToObj(i -> i % 2 == 0
                            ? new SyncSourceRequest("claude", "2026-12-15")
                            : new SyncSourceRequest("cursor", "not-a-date"))
                    .toList();
        }

        @Test
        @DisplayName("sources 상한은 32건이다")
        void 동기화요청_sources상한_32건() {
            // given
            // CLI 와 맞춘 계약값이다. 바꾸면 계약 문서와 CLI 를 함께 고쳐야 한다.

            // when
            int max = MAX_SOURCES;

            // then
            assertThat(max).isEqualTo(32);
        }

        @Test
        @DisplayName("sources 칸이 없으면(null) 빈 목록으로 맞추고 위반 없음")
        void 동기화요청_sources없음_빈목록이고위반없음() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, List.of(validRecord()), null, null);

            // when
            var violations = validator.validate(req);

            // then
            assertThat(req.sources()).isEmpty();
            assertThat(violations).isEmpty();
        }

        @Test
        @DisplayName("내용이 잘못된 sources 항목은 요청 검증에서 걸리지 않는다 - 항목 검사는 서비스 몫")
        void 동기화요청_sources항목내용잘못됨_위반없음() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, List.of(validRecord()), null,
                    java.util.Arrays.asList(new SyncSourceRequest("cursor", "2026-02-30"), null));

            // when
            var violations = validator.validate(req);

            // then
            assertThat(violations).isEmpty();
        }

        @Test
        @DisplayName("sources가 상한(32건)이면 위반 없음 - 경계")
        void 동기화요청_sources상한_위반없음() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, List.of(validRecord()), null, sources(MAX_SOURCES));

            // when
            var violations = validator.validate(req);

            // then
            assertThat(violations).isEmpty();
        }

        @Test
        @DisplayName("sources가 상한을 1건 넘으면 sources 위반")
        void 동기화요청_sources상한초과_위반발생() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, List.of(validRecord()), null, sources(MAX_SOURCES + 1));

            // when
            var violations = validator.validate(req);

            // then
            assertThat(hasViolationOn(violations, "sources")).isTrue();
        }

        @Test
        @DisplayName("sources만 있고 records와 runtimes가 비면 records 위반 - 원장은 데이터를 실은 요청에서만 전진")
        void 동기화요청_sources만있음_records위반() {
            // given
            SyncRequest req = new SyncRequest(VALID_UUID, List.of(), List.of(),
                    List.of(new SyncSourceRequest("claude", "2026-12-15")));

            // when
            var violations = validator.validate(req);

            // then
            assertThat(hasViolationOn(violations, "records")).isTrue();
        }
    }

    @Nested
    @DisplayName("TokenRecordRequest")
    class RecordReq {

        @ParameterizedTest(name = "date=\"{0}\" → 거부")
        @DisplayName("date가 blank/비ISO/null → date 위반")
        @NullSource
        @ValueSource(strings = {"", "   ", "06/11/2026", "2026.06.11", "june"})
        void 레코드_date무효_위반발생(String date) {
            // given
            TokenRecordRequest r = new TokenRecordRequest(date, "claude", 1, 1, 0, 0);

            // when
            var violations = validator.validate(r);

            // then
            assertThat(hasViolationOn(violations, "date")).isTrue();
        }

        @Test
        @DisplayName("date가 정확한 ISO(yyyy-MM-dd) → 위반 없음")
        void 레코드_dateISO_위반없음() {
            // given
            TokenRecordRequest r = new TokenRecordRequest("2026-06-11", "claude", 0, 0, 0, 0);

            // when
            var violations = validator.validate(r);

            // then
            assertThat(violations).isEmpty();
        }

        @ParameterizedTest(name = "model=\"{0}\" → 거부")
        @DisplayName("model이 blank/null → model 위반")
        @NullSource
        @ValueSource(strings = {"", "   "})
        void 레코드_model무효_위반발생(String model) {
            // given
            TokenRecordRequest r = new TokenRecordRequest("2026-06-11", model, 1, 1, 0, 0);

            // when
            var violations = validator.validate(r);

            // then
            assertThat(hasViolationOn(violations, "model")).isTrue();
        }

        @Test
        @DisplayName("토큰 4필드가 음수 → 각 필드 위반")
        void 레코드_토큰음수_각필드위반발생() {
            // given
            TokenRecordRequest r = new TokenRecordRequest("2026-06-11", "claude", -1, -1, -1, -1);

            // when
            var violations = validator.validate(r);

            // then
            assertThat(hasViolationOn(violations, "inputTok")).isTrue();
            assertThat(hasViolationOn(violations, "outputTok")).isTrue();
            assertThat(hasViolationOn(violations, "cacheReadTok")).isTrue();
            assertThat(hasViolationOn(violations, "cacheCreateTok")).isTrue();
        }

        @Test
        @DisplayName("토큰 4필드가 0(경계값) → 위반 없음")
        void 레코드_토큰0_위반없음() {
            // given
            TokenRecordRequest r = new TokenRecordRequest("2026-06-11", "claude", 0, 0, 0, 0);

            // when
            var violations = validator.validate(r);

            // then
            assertThat(violations).isEmpty();
        }

        @Test
        @DisplayName("model이 컬럼 폭(80자)이면 위반 없음 - 경계")
        void 레코드_model컬럼폭길이_위반없음() {
            // given
            TokenRecordRequest r = new TokenRecordRequest(
                    "2026-06-11", "m".repeat(MODEL_MAX_LENGTH), 1, 1, 0, 0);

            // when
            var violations = validator.validate(r);

            // then
            assertThat(violations).isEmpty();
        }

        @Test
        @DisplayName("model이 컬럼 폭을 1자 넘으면 model 위반 - DB 500 대신 400으로 막는다")
        void 레코드_model컬럼폭초과_위반발생() {
            // given: 제약이 없으면 INSERT 까지 내려가 Postgres 22001 이 나고,
            // saveRecords 가 @Transactional 이라 그 sync 배치 전체가 롤백된다
            TokenRecordRequest r = new TokenRecordRequest(
                    "2026-06-11", "m".repeat(MODEL_MAX_LENGTH + 1), 1, 1, 0, 0);

            // when
            var violations = validator.validate(r);

            // then
            assertThat(hasViolationOn(violations, "model")).isTrue();
        }

        @Test
        @DisplayName("토큰 4필드가 상한이면 위반 없음 - 경계")
        void 레코드_토큰상한_위반없음() {
            // given
            TokenRecordRequest r = new TokenRecordRequest(
                    "2026-06-11", "claude", TOKEN_MAX, TOKEN_MAX, TOKEN_MAX, TOKEN_MAX);

            // when
            var violations = validator.validate(r);

            // then
            assertThat(violations).isEmpty();
        }

        @Test
        @DisplayName("토큰 4필드가 상한을 1 넘으면 각 필드 위반 - bigint SUM 오버플로 차단")
        void 레코드_토큰상한초과_각필드위반발생() {
            // given: 상한이 없으면 Long.MAX 급 값이 저장되고, 이후 SUM(input_tok + cache_create_tok + output_tok) 이
            // Postgres 22003 을 던져 그 사용자 배지가 영구 500 이 된다 (자가 복구 불가)
            long over = TOKEN_MAX + 1;
            TokenRecordRequest r = new TokenRecordRequest("2026-06-11", "claude", over, over, over, over);

            // when
            var violations = validator.validate(r);

            // then
            assertThat(hasViolationOn(violations, "inputTok")).isTrue();
            assertThat(hasViolationOn(violations, "outputTok")).isTrue();
            assertThat(hasViolationOn(violations, "cacheReadTok")).isTrue();
            assertThat(hasViolationOn(violations, "cacheCreateTok")).isTrue();
        }
    }
}
