package com.tokenphage.api.domain.syncledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * AI Agent 도구의 숫자 코드와 source 문자열을 고정한다.
 * <p>
 * 숫자 코드는 DB 에 쌓이고 source 문자열은 CLI 가 같은 값을 보낸다. 값이 바뀌면 기존 원장 행과 CLI 요청이 어긋난다.
 */
@DisplayName("SyncSource 코드")
class SyncSourceTest {

    private static final String V10 = "/db/migration/V10__create_sync_source_ledger.sql";

    private static String ddl() {
        try (InputStream in = SyncSourceTest.class.getResourceAsStream(V10)) {
            assertThat(in).as("마이그레이션 리소스 %s", V10).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Nested
    @DisplayName("코드와 source 문자열")
    class Codes {

        @ParameterizedTest(name = "[{index}] {0} → {1}, \"{2}\"")
        @CsvSource({
                "CLAUDE, 1, claude",
                "CODEX, 2, codex",
                "OPENCODE, 3, opencode",
                "ANTIGRAVITY, 4, agy"
        })
        @DisplayName("코드조회_각상수_정해진숫자와문자열반환")
        void 코드조회_각상수_정해진숫자와문자열반환(SyncSource source, int expectedCode, String expectedSourceName) {
            // given

            // when
            int code = source.getCode();
            String sourceName = source.getSourceName();

            // then
            assertThat(code).isEqualTo(expectedCode);
            assertThat(sourceName).isEqualTo(expectedSourceName);
        }

        @Test
        @DisplayName("코드조회_모든상수_숫자와문자열이겹치지않음")
        void 코드조회_모든상수_숫자와문자열이겹치지않음() {
            // given
            // 상수를 추가하면 위 CsvSource 에도 숫자와 문자열을 고정해야 한다.
            SyncSource[] sources = SyncSource.values();

            // when
            long distinctCodes = Arrays.stream(sources).map(SyncSource::getCode).distinct().count();
            long distinctNames = Arrays.stream(sources).map(SyncSource::getSourceName).distinct().count();

            // then
            assertThat(sources).hasSize(4);
            assertThat(distinctCodes).isEqualTo(4);
            assertThat(distinctNames).isEqualTo(4);
        }

        @Test
        @DisplayName("코드조회_DDL컬럼_숫자타입")
        void 코드조회_DDL컬럼_숫자타입() {
            // given
            // 숫자 코드를 그대로 넣으므로 컬럼이 문자열로 바뀌면 저장 쿼리가 깨진다.

            // when
            String ddl = ddl();

            // then
            assertThat(ddl).containsPattern("source_code\\s+INT\\s+NOT NULL");
        }
    }

    @Nested
    @DisplayName("fromSourceName()")
    class FromSourceName {

        @ParameterizedTest(name = "\"{0}\" → {1}")
        @CsvSource({
                "claude, CLAUDE",
                "codex, CODEX",
                "opencode, OPENCODE",
                "agy, ANTIGRAVITY"
        })
        @DisplayName("문자열로찾기_등록된문자열_해당상수")
        void 문자열로찾기_등록된문자열_해당상수(String sourceName, SyncSource expected) {
            // given

            // when
            var result = SyncSource.fromSourceName(sourceName);

            // then
            assertThat(result).contains(expected);
        }

        @ParameterizedTest(name = "\"{0}\"")
        @NullSource
        @ValueSource(strings = {"cursor", "Claude", "CLAUDE", " claude", "antigravity", "1", ""})
        @DisplayName("문자열로찾기_없는문자열과대문자와null_빈결과")
        void 문자열로찾기_없는문자열과대문자와null_빈결과(String sourceName) {
            // given

            // when
            var result = SyncSource.fromSourceName(sourceName);

            // then
            assertThat(result).isEmpty();
        }
    }

    @Nested
    @DisplayName("fromCode()")
    class FromCode {

        @ParameterizedTest(name = "{0} → {1}")
        @CsvSource({
                "1, CLAUDE",
                "2, CODEX",
                "3, OPENCODE",
                "4, ANTIGRAVITY"
        })
        @DisplayName("숫자로찾기_등록된코드_해당상수")
        void 숫자로찾기_등록된코드_해당상수(Integer code, SyncSource expected) {
            // given

            // when
            var result = SyncSource.fromCode(code);

            // then
            assertThat(result).contains(expected);
        }

        @ParameterizedTest(name = "{0}")
        @NullSource
        @ValueSource(ints = {0, 5, -1})
        @DisplayName("숫자로찾기_없는코드와null_빈결과")
        void 숫자로찾기_없는코드와null_빈결과(Integer code) {
            // given

            // when
            var result = SyncSource.fromCode(code);

            // then
            assertThat(result).isEmpty();
        }
    }
}
