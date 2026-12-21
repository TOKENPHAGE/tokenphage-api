package com.tokenphage.api.integration;

import com.tokenphage.api.domain.syncledger.repository.SyncSourceLedgerRepository;
import com.tokenphage.api.domain.syncledger.repository.entity.SyncSourceLedger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * 원장 저장소의 쿼리(덮어쓰기, 행 분리, 조회 범위, 삭제, 생성·갱신 시각)를 실제 PostgreSQL 에 태워 검증한다.
 * <p>
 * 테스트마다 트랜잭션을 롤백해 공유 컨테이너 DB 에 행을 남기지 않는다.
 */
@Tag("integration")
@SpringBootTest
@Transactional
@DisplayName("SyncSourceLedgerRepository 저장·조회·삭제 쿼리")
class SyncSourceLedgerRepositoryIntegrationTest extends ContainerSupport {

    // 싱글턴 컨테이너 DB를 통합테스트 클래스들이 공유하므로 다른 클래스와 겹치지 않는 값을 쓴다.
    private static final long      GITHUB_ID       = 99930L;
    private static final long      OTHER_GITHUB_ID = 99931L;
    private static final UUID      DEVICE_ID       = UUID.fromString("b7eebc99-9c0b-4ef8-bb6d-6bb9bd380a88");
    private static final UUID      OTHER_DEVICE_ID = UUID.fromString("c8eebc99-9c0b-4ef8-bb6d-6bb9bd380a99");
    private static final LocalDate DAY             = LocalDate.of(2026, 12, 15);
    private static final int       CLAUDE          = 1;
    private static final int       CODEX           = 2;
    private static final int       OPENCODE        = 3;
    private static final int       ANTIGRAVITY     = 4;

    @Autowired
    private SyncSourceLedgerRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO users (github_id, username) VALUES (?, ?)", GITHUB_ID, "sync_ledger_repo");
        jdbc.update("INSERT INTO users (github_id, username) VALUES (?, ?)", OTHER_GITHUB_ID, "sync_ledger_other");
    }

    private List<LedgerRow> rowsOf(long githubId) {
        return jdbc.query("""
                SELECT device_id, source_code, last_sync_date
                FROM sync_source_ledger WHERE github_id = ?
                """,
                (rs, i) -> new LedgerRow(rs.getObject("device_id", UUID.class), rs.getInt("source_code"),
                        rs.getObject("last_sync_date", LocalDate.class)),
                githubId);
    }

    record LedgerRow(UUID deviceId, int sourceCode, LocalDate lastSyncDate) {
    }

    @Nested
    @DisplayName("upsertRecord() - 덮어쓰기 저장")
    class UpsertRecord {

        @Test
        @DisplayName("새 키면 한 줄을 저장한다")
        void 저장_새키_한줄저장() {
            // given

            // when
            repository.upsertRecord(GITHUB_ID, DEVICE_ID, CLAUDE, DAY);

            // then
            assertThat(rowsOf(GITHUB_ID)).containsExactly(new LedgerRow(DEVICE_ID, CLAUDE, DAY));
        }

        @ParameterizedTest(name = "{0} → {1}")
        @CsvSource({"2026-12-14, 2026-12-15", "2026-12-15, 2026-12-01", "2026-12-15, 2026-12-15"})
        @DisplayName("같은 키로 두 번 저장하면 한 줄이고 나중 날짜다 (날짜가 낮아져도 덮어쓴다)")
        void 저장_같은키두번_한줄에나중날짜(LocalDate first, LocalDate second) {
            // given
            repository.upsertRecord(GITHUB_ID, DEVICE_ID, CLAUDE, first);

            // when
            repository.upsertRecord(GITHUB_ID, DEVICE_ID, CLAUDE, second);

            // then
            assertThat(rowsOf(GITHUB_ID)).containsExactly(new LedgerRow(DEVICE_ID, CLAUDE, second));
        }

        @ParameterizedTest(name = "{0}만 다름")
        @CsvSource({
                "source, 2, b7eebc99-9c0b-4ef8-bb6d-6bb9bd380a88",
                "device, 1, c8eebc99-9c0b-4ef8-bb6d-6bb9bd380a99"
        })
        @DisplayName("source·기기 중 하나라도 다르면 별도 행이다")
        void 저장_키한칸다름_별도행(String differs, int sourceCode, UUID deviceId) {
            // given
            repository.upsertRecord(GITHUB_ID, DEVICE_ID, CLAUDE, DAY);

            // when
            repository.upsertRecord(GITHUB_ID, deviceId, sourceCode, DAY.minusDays(1));

            // then
            assertThat(rowsOf(GITHUB_ID)).containsExactlyInAnyOrder(
                    new LedgerRow(DEVICE_ID, CLAUDE, DAY),
                    new LedgerRow(deviceId, sourceCode, DAY.minusDays(1)));
        }

        @Test
        @DisplayName("사용자가 다르면 별도 행이다")
        void 저장_사용자다름_별도행() {
            // given
            repository.upsertRecord(GITHUB_ID, DEVICE_ID, CLAUDE, DAY);

            // when
            repository.upsertRecord(OTHER_GITHUB_ID, DEVICE_ID, CLAUDE, DAY.minusDays(3));

            // then
            assertThat(rowsOf(GITHUB_ID)).containsExactly(new LedgerRow(DEVICE_ID, CLAUDE, DAY));
            assertThat(rowsOf(OTHER_GITHUB_ID)).containsExactly(new LedgerRow(DEVICE_ID, CLAUDE, DAY.minusDays(3)));
        }

        @Test
        @DisplayName("새 행은 생성 시각과 갱신 시각이 채워진다")
        void 저장_새키_생성시각과갱신시각채움() {
            // given

            // when
            repository.upsertRecord(GITHUB_ID, DEVICE_ID, CLAUDE, DAY);

            // then
            Integer filled = jdbc.queryForObject("""
                    SELECT count(*) FROM sync_source_ledger
                    WHERE github_id = ? AND created_at IS NOT NULL AND updated_at IS NOT NULL
                    """, Integer.class, GITHUB_ID);
            assertThat(filled).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("findByGithubIdAndDeviceId() - 기기별 조회")
    class FindByGithubIdAndDeviceId {

        @Test
        @DisplayName("그 사용자·기기의 행만 돌려준다")
        void 조회_사용자와기기지정_그행만반환() {
            // given
            repository.upsertRecord(GITHUB_ID, DEVICE_ID, CLAUDE, DAY);
            repository.upsertRecord(GITHUB_ID, DEVICE_ID, CODEX, DAY.minusDays(5));
            repository.upsertRecord(GITHUB_ID, OTHER_DEVICE_ID, OPENCODE, DAY);
            repository.upsertRecord(OTHER_GITHUB_ID, DEVICE_ID, ANTIGRAVITY, DAY);

            // when
            List<SyncSourceLedger> result = repository.findByGithubIdAndDeviceId(GITHUB_ID, DEVICE_ID);

            // then
            assertThat(result)
                    .extracting(SyncSourceLedger::getGithubId, SyncSourceLedger::getDeviceId,
                            SyncSourceLedger::getSourceCode, SyncSourceLedger::getLastSyncDate)
                    .containsExactlyInAnyOrder(
                            tuple(GITHUB_ID, DEVICE_ID, CLAUDE, DAY),
                            tuple(GITHUB_ID, DEVICE_ID, CODEX, DAY.minusDays(5)));
        }

        @Test
        @DisplayName("행이 없으면 빈 목록이다")
        void 조회_행없음_빈목록() {
            // given
            repository.upsertRecord(GITHUB_ID, OTHER_DEVICE_ID, CLAUDE, DAY);

            // when
            List<SyncSourceLedger> result = repository.findByGithubIdAndDeviceId(GITHUB_ID, DEVICE_ID);

            // then
            assertThat(result).isEmpty();
        }
    }

    @Nested
    @DisplayName("deleteAllByGithubId() - 사용자별 삭제")
    class DeleteAllByGithubId {

        @Test
        @DisplayName("그 사용자의 모든 기기 행을 지우고 다른 사용자의 행은 남긴다")
        void 삭제_사용자지정_다른사용자행유지() {
            // given
            repository.upsertRecord(GITHUB_ID, DEVICE_ID, CLAUDE, DAY);
            repository.upsertRecord(GITHUB_ID, OTHER_DEVICE_ID, CODEX, DAY);
            repository.upsertRecord(OTHER_GITHUB_ID, DEVICE_ID, CLAUDE, DAY);

            // when
            int deleted = repository.deleteAllByGithubId(GITHUB_ID);

            // then
            assertThat(deleted).isEqualTo(2);
            assertThat(rowsOf(GITHUB_ID)).isEmpty();
            assertThat(rowsOf(OTHER_GITHUB_ID)).containsExactly(new LedgerRow(DEVICE_ID, CLAUDE, DAY));
        }

        @Test
        @DisplayName("행이 없으면 0을 돌려준다")
        void 삭제_행없음_0반환() {
            // given

            // when
            int deleted = repository.deleteAllByGithubId(GITHUB_ID);

            // then
            assertThat(deleted).isZero();
        }
    }
}
