package com.tokenphage.api.feature.sync.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.tokenphage.api.domain.syncledger.repository.SyncSourceLedgerRepository;
import com.tokenphage.api.domain.syncledger.repository.entity.SyncSourceLedger;
import com.tokenphage.api.feature.sync.dto.request.SyncRequest;
import com.tokenphage.api.feature.sync.dto.request.SyncSourceLookupRequest;
import com.tokenphage.api.feature.sync.dto.request.SyncSourceRequest;
import com.tokenphage.api.feature.sync.dto.response.SyncSourceResponse;
import com.tokenphage.api.feature.sync.dto.response.SyncSourcesResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * SyncSourceService 의 항목별 거부 분기, 저장 호출, 저장 로그, 예외 전파와 조회 응답 조립을 검증한다.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("SyncSourceService 단위 테스트")
class SyncSourceServiceTest {

    private static final long GITHUB_ID = -43L;
    private static final String DEVICE_ID = "a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a11";
    private static final UUID DEVICE_UUID = UUID.fromString(DEVICE_ID);

    @Mock
    private SyncSourceLedgerRepository ledgerRepo;

    @Mock
    private Jwt jwt;

    @InjectMocks
    private SyncSourceService service;

    private Logger serviceLogger;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        serviceLogger = (Logger) LoggerFactory.getLogger(SyncSourceService.class);
        logs = new ListAppender<>();
        logs.start();
        serviceLogger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        serviceLogger.detachAppender(logs);
    }

    private void givenUser() {
        given(jwt.getSubject()).willReturn(String.valueOf(GITHUB_ID));
    }

    private static SyncRequest request(SyncSourceRequest... sources) {
        return new SyncRequest(DEVICE_ID, List.of(), List.of(), Arrays.asList(sources));
    }

    private List<String> savedLogs() {
        return logs.list.stream().filter(event -> event.getLevel() == Level.INFO)
                .map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Nested
    @DisplayName("saveSources - 정상 저장")
    class SaveSourcesSuccess {

        @Test
        @DisplayName("등록된 도구 4종을 숫자 코드와 받은 날짜로 저장하고 저장한 도구를 받은 순서대로 한 줄 로그로 남긴다")
        void 원장저장_등록된도구4종_숫자코드로저장하고한줄로그() {
            // given
            givenUser();
            SyncRequest req = request(
                    new SyncSourceRequest("claude", "2026-12-15"),
                    new SyncSourceRequest("codex", "2026-12-14"),
                    new SyncSourceRequest("opencode", "2024-02-29"),
                    new SyncSourceRequest("agy", "2026-01-01"));

            // when
            service.saveSources(jwt, req);

            // then
            then(ledgerRepo).should().upsertRecord(GITHUB_ID, DEVICE_UUID, 1, LocalDate.of(2026, 12, 15));
            then(ledgerRepo).should().upsertRecord(GITHUB_ID, DEVICE_UUID, 2, LocalDate.of(2026, 12, 14));
            then(ledgerRepo).should().upsertRecord(GITHUB_ID, DEVICE_UUID, 3, LocalDate.of(2024, 2, 29));
            then(ledgerRepo).should().upsertRecord(GITHUB_ID, DEVICE_UUID, 4, LocalDate.of(2026, 1, 1));
            then(ledgerRepo).shouldHaveNoMoreInteractions();
            assertThat(savedLogs()).containsExactly(
                    "Sync sources saved: githubId=-43, sources=[claude, codex, opencode, agy]");
        }

        @Test
        @DisplayName("같은 source 가 두 번 오면 받은 순서대로 저장해 뒤 항목이 남는다")
        void 원장저장_같은source두번_받은순서대로저장() {
            // given
            givenUser();
            SyncRequest req = request(
                    new SyncSourceRequest("claude", "2026-12-15"),
                    new SyncSourceRequest("claude", "2026-12-10"));

            // when
            service.saveSources(jwt, req);

            // then
            InOrder order = inOrder(ledgerRepo);
            then(ledgerRepo).should(order).upsertRecord(GITHUB_ID, DEVICE_UUID, 1, LocalDate.of(2026, 12, 15));
            then(ledgerRepo).should(order).upsertRecord(GITHUB_ID, DEVICE_UUID, 1, LocalDate.of(2026, 12, 10));
            order.verifyNoMoreInteractions();
        }

        @Test
        @DisplayName("날짜 상한은 검사하지 않는다 - 먼 미래 날짜도 그대로 저장한다")
        void 원장저장_먼미래날짜_그대로저장() {
            // given: 미래 날짜 판단은 CLI 몫이다
            givenUser();
            SyncRequest req = request(new SyncSourceRequest("claude", "9999-12-31"));

            // when
            service.saveSources(jwt, req);

            // then
            then(ledgerRepo).should().upsertRecord(GITHUB_ID, DEVICE_UUID, 1, LocalDate.of(9999, 12, 31));
        }

        @Test
        @DisplayName("sources 가 비면 저장소와 JWT 를 건드리지 않는다")
        void 원장저장_빈목록_저장소미호출() {
            // given
            SyncRequest req = request();

            // when
            service.saveSources(jwt, req);

            // then
            then(ledgerRepo).shouldHaveNoInteractions();
            then(jwt).shouldHaveNoInteractions();
        }
    }

    @Nested
    @DisplayName("saveSources - 항목별 거부")
    class SaveSourcesRejection {

        @ParameterizedTest(name = "source={0}, lastSyncDate={1}")
        @CsvSource(nullValues = "NULL", value = {
                "cursor,   2026-12-15",
                "Claude,   2026-12-15",
                "antigravity, 2026-12-15",
                "1,        2026-12-15",
                "'',       2026-12-15",
                "NULL,     2026-12-15",
                "claude,   2026-02-30",
                "claude,   2026-13-01",
                "claude,   2026-00-10",
                "claude,   2026-12-00",
                "claude,   2026-12-32",
                "claude,   ' 2026-12-15'",
                "claude,   2026-12-15Z",
                "claude,   -026-12-15",
                "' claude', 2026-12-15",
                "claude,   2025-02-29",
                "claude,   0000-01-01",
                "claude,   2026-12-1",
                "claude,   20261215",
                "claude,   2026-12-15T00:00:00",
                "claude,   ''",
                "claude,   NULL"
        })
        @DisplayName("잘못된 항목 하나는 저장하지 않고 저장 로그도 남기지 않는다")
        void 원장저장_잘못된항목_저장도로그도없음(String source, String lastSyncDate) {
            // given
            givenUser();
            SyncRequest req = request(new SyncSourceRequest(source, lastSyncDate));

            // when
            service.saveSources(jwt, req);

            // then
            then(ledgerRepo).shouldHaveNoInteractions();
            assertThat(savedLogs()).isEmpty();
        }

        @Test
        @DisplayName("잘못된 항목이 섞여도 올바른 항목만 저장하고 저장한 도구만 한 줄 로그로 남긴다")
        void 원장저장_잘못된항목섞임_올바른항목만저장하고저장한도구만로그() {
            // given
            givenUser();
            SyncRequest req = request(
                    new SyncSourceRequest("cursor", "2026-12-15"),
                    new SyncSourceRequest("claude", "2026-12-15"),
                    new SyncSourceRequest("Claude", "2026-12-15"),
                    new SyncSourceRequest("codex", "2026-02-30"),
                    null,
                    new SyncSourceRequest(null, null),
                    new SyncSourceRequest("agy", "2026-12-14"));

            // when
            service.saveSources(jwt, req);

            // then
            then(ledgerRepo).should().upsertRecord(GITHUB_ID, DEVICE_UUID, 1, LocalDate.of(2026, 12, 15));
            then(ledgerRepo).should().upsertRecord(GITHUB_ID, DEVICE_UUID, 4, LocalDate.of(2026, 12, 14));
            then(ledgerRepo).shouldHaveNoMoreInteractions();
            assertThat(savedLogs()).containsExactly(
                    "Sync sources saved: githubId=-43, sources=[claude, agy]");
        }

        @Test
        @DisplayName("저장 중 DB 예외는 삼키지 않고 전파한다")
        void 원장저장_DB예외_전파() {
            // given
            givenUser();
            SyncRequest req = request(new SyncSourceRequest("claude", "2026-12-15"));
            willThrow(new DataIntegrityViolationException("ledger write failed"))
                    .given(ledgerRepo).upsertRecord(GITHUB_ID, DEVICE_UUID, 1, LocalDate.of(2026, 12, 15));

            // when
            // then
            assertThatThrownBy(() -> service.saveSources(jwt, req))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("ledger write failed");
            assertThat(savedLogs()).isEmpty();
        }
    }

    @Nested
    @DisplayName("saveSources - 저장 도중 실패")
    class SaveSourcesMidFailure {

        @Test
        @DisplayName("둘째 항목 저장이 실패하면 예외를 전파하고 뒤 항목은 저장하지 않으며 저장 로그도 남기지 않는다")
        void 원장저장_둘째항목DB예외_전파하고뒤항목미저장하고로그없음() {
            // given: 앞 항목의 롤백은 트랜잭션이 맡는다
            givenUser();
            SyncRequest req = request(
                    new SyncSourceRequest("claude", "2026-12-15"),
                    new SyncSourceRequest("codex", "2026-12-15"),
                    new SyncSourceRequest("agy", "2026-12-15"));
            willAnswer(invocation -> {
                if (invocation.getArgument(2, Integer.class) == 2) {
                    throw new DataIntegrityViolationException("ledger write failed");
                }
                return null;
            }).given(ledgerRepo).upsertRecord(any(), any(), anyInt(), any());

            // when
            Throwable thrown = catchThrowable(() -> service.saveSources(jwt, req));

            // then
            assertThat(thrown).isInstanceOf(DataIntegrityViolationException.class);
            then(ledgerRepo).should().upsertRecord(GITHUB_ID, DEVICE_UUID, 1, LocalDate.of(2026, 12, 15));
            then(ledgerRepo).should().upsertRecord(GITHUB_ID, DEVICE_UUID, 2, LocalDate.of(2026, 12, 15));
            then(ledgerRepo).shouldHaveNoMoreInteractions();
            assertThat(savedLogs()).isEmpty();
        }
    }

    @Nested
    @DisplayName("findSources - 조회")
    class FindSources {

        private SyncSourceLedger row(int sourceCode, LocalDate lastSyncDate) {
            SyncSourceLedger row = mock(SyncSourceLedger.class);
            given(row.getSourceCode()).willReturn(sourceCode);
            lenient().when(row.getLastSyncDate()).thenReturn(lastSyncDate);
            return row;
        }

        @Test
        @DisplayName("JWT 사용자와 deviceId 로 조회한 행의 숫자 코드를 source 문자열로, 날짜를 yyyy-MM-dd 로 돌려준다")
        void 원장조회_행있음_source문자열과날짜문자열로조립() {
            // given
            givenUser();
            List<SyncSourceLedger> rows = List.of(
                    row(1, LocalDate.of(2026, 12, 14)),
                    row(4, LocalDate.of(2026, 1, 5)));
            given(ledgerRepo.findByGithubIdAndDeviceId(GITHUB_ID, DEVICE_UUID)).willReturn(rows);

            // when
            SyncSourcesResponse result = service.findSources(jwt, new SyncSourceLookupRequest(DEVICE_ID));

            // then
            assertThat(result.sources()).containsExactly(
                    new SyncSourceResponse("claude", "2026-12-14"),
                    new SyncSourceResponse("agy", "2026-01-05"));
        }

        @Test
        @DisplayName("등록되지 않은 숫자 코드의 행은 응답에서 뺀다")
        void 원장조회_등록안된코드행섞임_그행만빼고반환() {
            // given: 새 도구를 추가한 버전이 저장한 행을 이전 버전이 읽는 경우
            givenUser();
            List<SyncSourceLedger> rows = List.of(
                    row(99, LocalDate.of(2026, 12, 14)),
                    row(2, LocalDate.of(2026, 12, 10)));
            given(ledgerRepo.findByGithubIdAndDeviceId(GITHUB_ID, DEVICE_UUID)).willReturn(rows);

            // when
            SyncSourcesResponse result = service.findSources(jwt, new SyncSourceLookupRequest(DEVICE_ID));

            // then
            assertThat(result.sources()).containsExactly(new SyncSourceResponse("codex", "2026-12-10"));
        }

        @Test
        @DisplayName("행이 없으면 빈 목록을 돌려주고 저장하지 않는다")
        void 원장조회_행없음_빈목록이고저장없음() {
            // given
            givenUser();
            given(ledgerRepo.findByGithubIdAndDeviceId(GITHUB_ID, DEVICE_UUID)).willReturn(List.of());

            // when
            SyncSourcesResponse result = service.findSources(jwt, new SyncSourceLookupRequest(DEVICE_ID));

            // then
            assertThat(result.sources()).isEmpty();
            then(ledgerRepo).should().findByGithubIdAndDeviceId(GITHUB_ID, DEVICE_UUID);
            then(ledgerRepo).shouldHaveNoMoreInteractions();
        }
    }
}
