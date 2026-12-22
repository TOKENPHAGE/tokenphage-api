package com.tokenphage.api.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.core.ContextBase;
import ch.qos.logback.core.rolling.helper.FileNamePattern;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.logging.logback.RollingPolicySystemProperty;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertyResolver;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.ClassPathResource;

/**
 * 운영 로그 파일의 이름·보관 정책과 logback 설정의 변수 이름을 검증한다.
 * <p>
 * 키와 변수 이름이 Boot·Logback과 문자열로만 이어져 컴파일러가 잡아주지 못한다.
 * 문자열 계산만 하고 파일을 만들지 않는다.
 */
class ProdLoggingPolicyTest {

    private static final String FILE_NAME_PATTERN = "logging.logback.rollingpolicy.file-name-pattern";
    private static final String MAX_HISTORY = "logging.logback.rollingpolicy.max-history";
    private static final String CLEAN_HISTORY_ON_START = "logging.logback.rollingpolicy.clean-history-on-start";

    @Nested
    @DisplayName("기본값")
    class DefaultTest {

        @Test
        @DisplayName("기본값_보관은_30일이고_기동_때_정리한다")
        void 기본값_보관은_30일이고_기동_때_정리한다() throws IOException {
            // given

            // when
            PropertyResolver result = prodYml();

            // then
            assertThat(result.getProperty(MAX_HISTORY)).isEqualTo("30");
            assertThat(result.getProperty(CLEAN_HISTORY_ON_START)).isEqualTo("true");
        }

        @Test
        @DisplayName("기본값_파일명_패턴은_app_logs의_tkpg_api_날짜_log다")
        void 기본값_파일명_패턴은_app_logs의_tkpg_api_날짜_log다() throws IOException {
            // given

            // when
            PropertyResolver result = prodYml();

            // then
            assertThat(result.getProperty(FILE_NAME_PATTERN)).isEqualTo("/app/logs/tkpg-api-%d{yyyy-MM-dd}.log");
        }
    }

    @Nested
    @DisplayName("파일명 계산")
    class FileNameTest {

        @Test
        @DisplayName("파일명_서버_시간대의_자정_전후는_서로_다른_날짜_파일이_된다")
        void 파일명_서버_시간대의_자정_전후는_서로_다른_날짜_파일이_된다() throws IOException {
            // given
            FileNamePattern pattern = new FileNamePattern(
                    prodYml().getRequiredProperty(FILE_NAME_PATTERN), new ContextBase());
            Stream<LocalDateTime> aroundMidnight = Stream.of(
                    LocalDateTime.of(2026, 12, 21, 23, 59, 59),
                    LocalDateTime.of(2026, 12, 22, 0, 0, 1));

            // when
            List<String> result = aroundMidnight
                    .map(time -> pattern.convert(time.atZone(ZoneId.systemDefault()).toInstant())).toList();

            // then
            assertThat(result).containsExactly(
                    "/app/logs/tkpg-api-2026-12-21.log",
                    "/app/logs/tkpg-api-2026-12-22.log");
        }
    }

    @Nested
    @DisplayName("환경 변수 재정의")
    class OverrideTest {

        @Test
        @DisplayName("재정의_LOG_DIR과_LOG_MAX_HISTORY를_주면_값이_바뀐다")
        void 재정의_LOG_DIR과_LOG_MAX_HISTORY를_주면_값이_바뀐다() throws IOException {
            // given
            MapPropertySource env = new MapPropertySource("env",
                    Map.of("LOG_DIR", "/data/logs", "LOG_MAX_HISTORY", "7"));

            // when
            PropertyResolver result = prodYml(env);

            // then
            assertThat(result.getProperty(FILE_NAME_PATTERN)).startsWith("/data/logs/");
            assertThat(result.getProperty(MAX_HISTORY)).isEqualTo("7");
        }
    }

    @Nested
    @DisplayName("logback-spring.xml 연결")
    class LogbackXmlTest {

        @Test
        @DisplayName("연결_logback_설정이_Boot가_내보내는_변수_이름을_쓴다")
        void 연결_logback_설정이_Boot가_내보내는_변수_이름을_쓴다() throws IOException {
            // given
            // 보관값 변수 이름이 틀리면 경고만 남고 삭제가 꺼진다.
            ClassPathResource xml = new ClassPathResource("logback-spring.xml");

            // when
            String result = xml.getContentAsString(StandardCharsets.UTF_8);

            // then
            assertThat(result).contains(
                    "${" + RollingPolicySystemProperty.FILE_NAME_PATTERN.getEnvironmentVariableName() + "}",
                    "${" + RollingPolicySystemProperty.MAX_HISTORY.getEnvironmentVariableName() + "}",
                    "${" + RollingPolicySystemProperty.CLEAN_HISTORY_ON_START.getEnvironmentVariableName() + "}");
        }
    }

    /** application-prod.yml을 읽는다. 환경 변수 소스가 없어 재정의하지 않은 값은 yml 기본값으로 풀린다. */
    private static PropertyResolver prodYml(PropertySource<?>... overrides) throws IOException {
        MutablePropertySources sources = new MutablePropertySources();
        Stream.of(overrides).forEach(sources::addLast);
        new YamlPropertySourceLoader()
                .load("application-prod", new ClassPathResource("application-prod.yml"))
                .forEach(sources::addLast);
        return new PropertySourcesPropertyResolver(sources);
    }
}
