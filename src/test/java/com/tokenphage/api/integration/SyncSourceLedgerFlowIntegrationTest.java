package com.tokenphage.api.integration;

import com.tokenphage.api.feature.auth.service.JwtIssuer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 도구별 마지막 sync 날짜가 /api/sync 로 저장되고 /api/sync/sources 로 조회되며 /api/reset 으로 지워지는지
 * 실제 HTTP 경로와 PostgreSQL 로 검증한다.
 * <p>
 * 본문은 CLI 가 보내는 모양 그대로의 원문 문자열이다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("도구별 sync 날짜 원장 저장·조회·초기화")
class SyncSourceLedgerFlowIntegrationTest extends ContainerSupport {

    // 싱글턴 컨테이너 DB를 통합테스트 클래스들이 공유하므로 다른 클래스와 겹치지 않는 값을 쓴다.
    private static final long   GITHUB_ID       = 99932L;
    private static final long   OTHER_GITHUB_ID = 99933L;
    private static final String USERNAME        = "cli_sync_ledger";
    private static final String OTHER_USERNAME  = "cli_sync_ledger_other";
    private static final String DEVICE_ID       = "d9eebc99-9c0b-4ef8-bb6d-6bb9bd380a10";
    private static final String OTHER_DEVICE_ID = "e0eebc99-9c0b-4ef8-bb6d-6bb9bd380a21";

    private static final String RECORDS_JSON = """
            [{"date":"2026-12-15","model":"claude-opus-4-1","inputTok":1,"outputTok":2,"cacheReadTok":3,"cacheCreateTok":4}]""";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @LocalServerPort
    private int port;

    @Autowired private JwtIssuer jwtIssuer;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;

    private final TestRestTemplate rest = new TestRestTemplate();

    @BeforeEach
    void setUp() {
        redis.delete("cooldown:reset:" + GITHUB_ID);
    }

    @AfterEach
    void cleanUp() {
        // RANDOM_PORT + 실제 HTTP라 롤백이 통하지 않아 직접 지운다 (FK 역순)
        for (long githubId : List.of(GITHUB_ID, OTHER_GITHUB_ID)) {
            jdbc.update("DELETE FROM sync_source_ledger WHERE github_id = ?", githubId);
            jdbc.update("DELETE FROM daily_agent_runtime WHERE github_id = ?", githubId);
            jdbc.update("DELETE FROM daily_token_usage WHERE github_id = ?", githubId);
            jdbc.update("DELETE FROM users WHERE github_id = ?", githubId);
        }
        redis.delete("cooldown:reset:" + GITHUB_ID);
    }

    private static String syncBody(String deviceId, String sourcesJson) {
        return """
                {"deviceId":"%s","records":%s,"sources":%s}""".formatted(deviceId, RECORDS_JSON, sourcesJson);
    }

    private HttpHeaders headers(long githubId, String username) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtIssuer.issue(githubId, username));
        return headers;
    }

    private ResponseEntity<String> sync(long githubId, String username, String body) {
        return rest.exchange("http://localhost:" + port + "/api/sync", HttpMethod.POST,
                new HttpEntity<>(body, headers(githubId, username)), String.class);
    }

    private ResponseEntity<String> lookup(long githubId, String username, String deviceId) {
        return rest.exchange("http://localhost:" + port + "/api/sync/sources?deviceId=" + deviceId, HttpMethod.GET,
                new HttpEntity<>(headers(githubId, username)), String.class);
    }

    private long count(String table, long githubId) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE github_id = ?", Long.class, githubId);
    }

    private List<LedgerRow> ledgerRows(long githubId) {
        return jdbc.query("""
                SELECT device_id::text AS device_id, source_code, last_sync_date::text AS last_sync_date
                FROM sync_source_ledger WHERE github_id = ?
                """,
                (rs, i) -> new LedgerRow(rs.getString("device_id"), rs.getInt("source_code"), rs.getString("last_sync_date")),
                githubId);
    }

    record LedgerRow(String deviceId, int sourceCode, String lastSyncDate) {
    }

    @Test
    @DisplayName("기록이 없는 기기로 조회하면 200 과 빈 sources 를 주고 아무 행도 만들지 않는다")
    void 조회_기록없는기기_200빈목록이고행생성없음() {
        // given
        long usersBefore = count("users", GITHUB_ID);

        // when
        ResponseEntity<String> res = lookup(GITHUB_ID, USERNAME, DEVICE_ID);

        // then
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(JSON.readTree(res.getBody())).isEqualTo(JSON.readTree("{\"sources\":[]}"));
        assertThat(usersBefore).isZero();
        assertThat(count("users", GITHUB_ID)).isZero();
        assertThat(count("sync_source_ledger", GITHUB_ID)).isZero();
    }

    @Test
    @DisplayName("sources 를 실은 sync 뒤 같은 기기 조회에만 그 줄이 나온다")
    void 동기화_sources있음_같은기기조회에만그줄반환() {
        // given
        String body = syncBody(DEVICE_ID, "[{\"source\":\"claude\",\"lastSyncDate\":\"2026-12-15\"}]");

        // when
        ResponseEntity<String> synced = sync(GITHUB_ID, USERNAME, body);

        // then: 응답 본문은 sources 칸이 생기기 전과 같다
        assertThat(synced.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(JSON.readTree(synced.getBody())).isEqualTo(JSON.readTree("{\"runtimes\":{\"accepted\":0,\"rejected\":0}}"));
        assertThat(JSON.readTree(lookup(GITHUB_ID, USERNAME, DEVICE_ID).getBody()))
                .isEqualTo(JSON.readTree("{\"sources\":[{\"source\":\"claude\",\"lastSyncDate\":\"2026-12-15\"}]}"));
        assertThat(JSON.readTree(lookup(GITHUB_ID, USERNAME, OTHER_DEVICE_ID).getBody()))
                .isEqualTo(JSON.readTree("{\"sources\":[]}"));
        assertThat(JSON.readTree(lookup(OTHER_GITHUB_ID, OTHER_USERNAME, DEVICE_ID).getBody()))
                .isEqualTo(JSON.readTree("{\"sources\":[]}"));
    }

    @Test
    @DisplayName("같은 기기·도구로 다시 보내면 한 줄이고 나중 날짜다 (낮은 날짜로도 덮어쓴다)")
    void 동기화_같은도구다시보냄_한줄에나중날짜() {
        // given
        sync(GITHUB_ID, USERNAME, syncBody(DEVICE_ID, "[{\"source\":\"claude\",\"lastSyncDate\":\"2026-12-15\"}]"));

        // when
        ResponseEntity<String> res = sync(GITHUB_ID, USERNAME,
                syncBody(DEVICE_ID, "[{\"source\":\"claude\",\"lastSyncDate\":\"2026-12-01\"}]"));

        // then
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ledgerRows(GITHUB_ID)).containsExactly(new LedgerRow(DEVICE_ID, 1, "2026-12-01"));
        // 생성 시각은 그대로 두고 갱신 시각만 새로 쓴다
        Boolean updatedLater = jdbc.queryForObject(
                "SELECT updated_at > created_at FROM sync_source_ledger WHERE github_id = ?", Boolean.class, GITHUB_ID);
        assertThat(updatedLater).isTrue();
    }

    @Test
    @DisplayName("잘못된 항목과 중복 source 가 섞여도 200 이고 올바른 항목만, 중복은 뒤 항목이 남는다")
    void 동기화_잘못된항목과중복섞임_200이고올바른항목만저장() {
        // given
        String sources = """
                [{"source":"cursor","lastSyncDate":"2026-12-15"},
                 {"source":"Claude","lastSyncDate":"2026-12-15"},
                 {"source":"codex","lastSyncDate":"2026-02-30"},
                 null,
                 {"source":"opencode"},
                 {"lastSyncDate":"2026-12-15"},
                 {"source":"claude","lastSyncDate":"2026-12-15"},
                 {"source":"agy","lastSyncDate":"2026-12-14"},
                 {"source":"claude","lastSyncDate":"2026-12-13"}]""";

        // when
        ResponseEntity<String> res = sync(GITHUB_ID, USERNAME, syncBody(DEVICE_ID, sources));

        // then
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ledgerRows(GITHUB_ID)).containsExactlyInAnyOrder(
                new LedgerRow(DEVICE_ID, 1, "2026-12-13"),
                new LedgerRow(DEVICE_ID, 4, "2026-12-14"));
    }

    @Test
    @DisplayName("sources 만 있고 records 와 runtimes 가 없으면 400 이고 원장은 그대로다")
    void 동기화_sources만있음_400이고원장그대로() {
        // given
        String body = """
                {"deviceId":"%s","sources":[{"source":"claude","lastSyncDate":"2026-12-15"}]}""".formatted(DEVICE_ID);

        // when
        ResponseEntity<String> res = sync(GITHUB_ID, USERNAME, body);

        // then
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(count("sync_source_ledger", GITHUB_ID)).isZero();
    }

    @Test
    @DisplayName("reset 은 그 사용자의 모든 기기 원장을 지우고 다른 사용자의 원장은 남긴다")
    void 초기화_여러기기원장있음_내원장만전부삭제() {
        // given
        String sources = "[{\"source\":\"claude\",\"lastSyncDate\":\"2026-12-15\"},{\"source\":\"codex\",\"lastSyncDate\":\"2026-12-10\"}]";
        sync(GITHUB_ID, USERNAME, syncBody(DEVICE_ID, sources));
        sync(GITHUB_ID, USERNAME, syncBody(OTHER_DEVICE_ID, sources));
        sync(OTHER_GITHUB_ID, OTHER_USERNAME, syncBody(DEVICE_ID, sources));
        assertThat(count("sync_source_ledger", GITHUB_ID)).isEqualTo(4L);

        // when
        ResponseEntity<Void> reset = rest.exchange("http://localhost:" + port + "/api/reset", HttpMethod.POST,
                new HttpEntity<>(headers(GITHUB_ID, USERNAME)), Void.class);

        // then
        assertThat(reset.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(count("sync_source_ledger", GITHUB_ID)).isZero();
        assertThat(JSON.readTree(lookup(GITHUB_ID, USERNAME, DEVICE_ID).getBody()))
                .isEqualTo(JSON.readTree("{\"sources\":[]}"));
        assertThat(count("sync_source_ledger", OTHER_GITHUB_ID)).isEqualTo(2L);
    }

    @Test
    @DisplayName("같은 기기·도구의 sync 가 동시에 와도 전부 200 이고 한 줄만 남는다")
    void 동기화_같은키동시요청_전부200이고한줄() {
        // given: 수동 sync 와 오토싱크가 겹치는 경우
        String body = syncBody(DEVICE_ID, "[{\"source\":\"claude\",\"lastSyncDate\":\"2026-12-15\"}]");

        // when
        List<HttpStatus> statuses = IntStream.range(0, 8)
                .mapToObj(i -> CompletableFuture.supplyAsync(() -> (HttpStatus) sync(GITHUB_ID, USERNAME, body).getStatusCode()))
                .toList().stream().map(CompletableFuture::join).toList();

        // then
        assertThat(statuses).hasSize(8).containsOnly(HttpStatus.OK);
        assertThat(ledgerRows(GITHUB_ID)).containsExactly(new LedgerRow(DEVICE_ID, 1, "2026-12-15"));
    }

    @Test
    @DisplayName("미래 날짜도 받은 그대로 저장하고 그대로 돌려준다")
    void 동기화_미래날짜_그대로저장하고그대로조회() {
        // given: 미래 날짜 판단은 CLI 몫이다
        String body = syncBody(DEVICE_ID, "[{\"source\":\"codex\",\"lastSyncDate\":\"2099-01-01\"}]");

        // when
        ResponseEntity<String> synced = sync(GITHUB_ID, USERNAME, body);

        // then
        assertThat(synced.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(JSON.readTree(lookup(GITHUB_ID, USERNAME, DEVICE_ID).getBody()))
                .isEqualTo(JSON.readTree("{\"sources\":[{\"source\":\"codex\",\"lastSyncDate\":\"2099-01-01\"}]}"));
    }
}
