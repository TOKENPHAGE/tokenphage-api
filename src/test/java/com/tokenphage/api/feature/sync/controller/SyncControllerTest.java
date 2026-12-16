package com.tokenphage.api.feature.sync.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tokenphage.api.config.SecurityConfig;
import com.tokenphage.api.feature.sync.dto.request.SyncRequest;
import com.tokenphage.api.feature.sync.dto.request.SyncSourceLookupRequest;
import com.tokenphage.api.feature.sync.dto.request.SyncSourceRequest;
import com.tokenphage.api.feature.sync.dto.request.TokenRecordRequest;
import com.tokenphage.api.feature.sync.dto.response.RuntimeSyncResultResponse;
import com.tokenphage.api.feature.sync.dto.response.SyncResponse;
import com.tokenphage.api.feature.sync.dto.response.SyncSourceResponse;
import com.tokenphage.api.feature.sync.dto.response.SyncSourcesResponse;
import com.tokenphage.api.feature.sync.service.SyncOrchestrator;
import com.tokenphage.api.feature.sync.service.SyncSourceService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SyncController 의 HTTP 계약을 검증한다.
 * <p>
 * DTO 제약 자체는 SyncValidationTest 가 Validator 로 직접 검증한다. 여기서 보는 것은
 * 그 제약이 실제 요청 경로에 배선되어 400 으로 나가는지, 그리고 미인증이 401 로 막히는지다.
 * 이 배선이 끊기면 잘못된 요청이 서비스까지 내려가 500 으로 바뀐다.
 * <p>
 * SecurityConfig 를 함께 올려 /api/sync 의 authenticated() 규칙까지 검증한다.
 * 오케스트레이터는 mock 이라 DB·Redis 는 쓰지 않는다.
 */
@WebMvcTest(SyncController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "badge.jwt-secret=webmvctest-dummy-secret-key-0123456789")
@DisplayName("/api/sync HTTP 계약")
class SyncControllerTest {

    private static final String PATH = "/api/sync";
    private static final String VALID_UUID = "550e8400-e29b-41d4-a716-446655440000";

    @Autowired
    private MockMvc mockMvc;

    /** 슬라이스에 ObjectMapper 빈이 없어 직접 만든다. 평범한 record 직렬화라 Spring 설정이 필요 없다. */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @MockitoBean
    private SyncOrchestrator syncOrchestrator;

    @MockitoBean
    private SyncSourceService syncSourceService;

    private String body(String deviceId) throws Exception {
        TokenRecordRequest record = new TokenRecordRequest("2026-06-11", "claude-opus-4", 1, 1, 0, 0);
        return OBJECT_MAPPER.writeValueAsString(new SyncRequest(deviceId, List.of(record)));
    }

    @Nested
    @DisplayName("정상 요청")
    class Success {

        @Test
        @DisplayName("동기화_인증된유효요청_200반환")
        void 동기화_인증된유효요청_200반환() throws Exception {
            // given
            String json = body(VALID_UUID);

            // when / then
            mockMvc.perform(post(PATH).with(jwt())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json))
                    .andExpect(status().isOk());
        }
    }

    @Nested
    @DisplayName("필드값 validation")
    class Validation {

        @Test
        @DisplayName("동기화_deviceId가UUID아님_400반환")
        void 동기화_deviceId가UUID아님_400반환() throws Exception {
            // given: @Valid 가 빠지면 이 값이 서비스까지 내려가 UUID.fromString 에서 500 이 된다
            String json = body("not-a-uuid");

            // when / then
            mockMvc.perform(post(PATH).with(jwt())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("동기화_검증실패_오케스트레이터미호출")
        void 동기화_검증실패_오케스트레이터미호출() throws Exception {
            // given
            String json = body("not-a-uuid");

            // when
            mockMvc.perform(post(PATH).with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json));

            // then: 검증이 서비스 앞에서 끊어야 한다
            then(syncOrchestrator).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("동기화_깨진JSON_400반환")
        void 동기화_깨진JSON_400반환() throws Exception {
            // given
            String malformed = "{\"deviceId\": ";

            // when / then
            mockMvc.perform(post(PATH).with(jwt())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(malformed))
                    .andExpect(status().isBadRequest());
        }
    }

    @Nested
    @DisplayName("인증")
    class Authentication {

        @Test
        @DisplayName("동기화_미인증_401반환")
        void 동기화_미인증_401반환() throws Exception {
            // given
            String json = body(VALID_UUID);

            // when / then: /api/sync 는 authenticated() 다
            mockMvc.perform(post(PATH)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("동기화_미인증_오케스트레이터미호출")
        void 동기화_미인증_오케스트레이터미호출() throws Exception {
            // given
            String json = body(VALID_UUID);

            // when
            mockMvc.perform(post(PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json));

            // then
            then(syncOrchestrator).shouldHaveNoInteractions();
        }
    }

    @Nested
    @DisplayName("runtimes 칸 하위호환")
    class RuntimesContract {

        // record 를 직렬화하면 "runtimes":null 이 붙어 '칸 없음'이 재현되지 않으므로 원본 JSON 문자열로 보낸다
        private static final String RECORD_JSON = """
                {"date":"2026-06-11","model":"claude-opus-4","inputTok":1,"outputTok":1,"cacheReadTok":0,"cacheCreateTok":0}""";
        private static final String RUNTIME_JSON = """
                {"date":"2026-10-09","source":"claude","model":"claude-opus-4-1","runtimeMs":7200000}""";

        private ResultActions postJson(String json) throws Exception {
            return mockMvc.perform(post(PATH).with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json));
        }

        @Test
        @DisplayName("동기화_runtimes칸없음_200과0건결과본문")
        void 동기화_runtimes칸없음_200과0건결과본문() throws Exception {
            // given
            String json = """
                    {"deviceId":"%s","records":[%s]}""".formatted(VALID_UUID, RECORD_JSON);
            given(syncOrchestrator.sync(any(Jwt.class), any(SyncRequest.class)))
                    .willReturn(new SyncResponse(new RuntimeSyncResultResponse(0, 0)));

            // when / then: 칸이 없어도 결과 본문을 준다(옛 CLI 는 본문을 무시함)
            postJson(json)
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(content().json("{\"runtimes\":{\"accepted\":0,\"rejected\":0}}", JsonCompareMode.STRICT));
        }

        @Test
        @DisplayName("동기화_runtimes칸있음_200결과본문")
        void 동기화_runtimes칸있음_200결과본문() throws Exception {
            // given
            String json = """
                    {"deviceId":"%s","records":[%s],"runtimes":[%s,%s,%s]}"""
                    .formatted(VALID_UUID, RECORD_JSON, RUNTIME_JSON, RUNTIME_JSON, RUNTIME_JSON);
            given(syncOrchestrator.sync(any(Jwt.class), any(SyncRequest.class)))
                    .willReturn(new SyncResponse(new RuntimeSyncResultResponse(2, 1)));

            // when / then
            postJson(json)
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(content().json("{\"runtimes\":{\"accepted\":2,\"rejected\":1}}", JsonCompareMode.STRICT));
        }

        @ParameterizedTest(name = "{0}")
        @DisplayName("동기화_records와runtimes둘다빔_400과기존본문")
        @ValueSource(strings = {
                "{\"deviceId\":\"550e8400-e29b-41d4-a716-446655440000\",\"records\":[]}",
                "{\"deviceId\":\"550e8400-e29b-41d4-a716-446655440000\",\"records\":[],\"runtimes\":[]}",
                "{\"deviceId\":\"550e8400-e29b-41d4-a716-446655440000\"}"
        })
        void 동기화_records와runtimes둘다빔_400과기존본문(String json) throws Exception {
            // given: 2026.8.1까지 빈 records 를 보냈을 때 받던 400 본문이 바뀌면 안 된다

            // when / then
            postJson(json)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.message").value("records: records must not be empty"));
        }
    }

    @Nested
    @DisplayName("sources 칸")
    class SourcesContract {

        @Test
        @DisplayName("동기화_sources칸있음_오케스트레이터에그대로전달")
        void 동기화_sources칸있음_오케스트레이터에그대로전달() throws Exception {
            // given: JSON 키 이름(sources, source, lastSyncDate)이 CLI 와 맞춘 계약이다
            String json = """
                    {"deviceId":"%s",
                     "records":[{"date":"2026-12-15","model":"claude-opus-4-1","inputTok":1,"outputTok":2,"cacheReadTok":3,"cacheCreateTok":4}],
                     "sources":[{"source":"claude","lastSyncDate":"2026-12-15"},{"source":"cursor","lastSyncDate":"2026-02-30"}]}"""
                    .formatted(VALID_UUID);
            ArgumentCaptor<SyncRequest> captor = ArgumentCaptor.forClass(SyncRequest.class);

            // when
            ResultActions result = mockMvc.perform(post(PATH).with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json));

            // then: 잘못된 항목도 400 없이 서비스까지 내려간다
            result.andExpect(status().isOk());
            then(syncOrchestrator).should().sync(any(Jwt.class), captor.capture());
            assertThat(captor.getValue().sources()).containsExactly(
                    new SyncSourceRequest("claude", "2026-12-15"),
                    new SyncSourceRequest("cursor", "2026-02-30"));
        }

        @Test
        @DisplayName("동기화_sources33건_400반환")
        void 동기화_sources33건_400반환() throws Exception {
            // given
            String items = java.util.stream.IntStream.range(0, 33)
                    .mapToObj(i -> "{\"source\":\"claude\",\"lastSyncDate\":\"2026-12-15\"}")
                    .collect(java.util.stream.Collectors.joining(","));
            String json = """
                    {"deviceId":"%s",
                     "records":[{"date":"2026-12-15","model":"claude-opus-4-1","inputTok":1,"outputTok":2,"cacheReadTok":3,"cacheCreateTok":4}],
                     "sources":[%s]}""".formatted(VALID_UUID, items);

            // when
            ResultActions result = mockMvc.perform(post(PATH).with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json));

            // then
            result.andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.message").value("sources: sources must not exceed 32 entries"));
            then(syncOrchestrator).shouldHaveNoInteractions();
        }
    }

    @Nested
    @DisplayName("GET /api/sync/sources")
    class FindSources {

        private static final String SOURCES_PATH = "/api/sync/sources";

        @Test
        @DisplayName("조회_인증된유효요청_200과도구별날짜본문")
        void 조회_인증된유효요청_200과도구별날짜본문() throws Exception {
            // given
            given(syncSourceService.findSources(any(Jwt.class), eq(new SyncSourceLookupRequest(VALID_UUID))))
                    .willReturn(new SyncSourcesResponse(List.of(
                            new SyncSourceResponse("claude", "2026-12-14"),
                            new SyncSourceResponse("codex", "2026-12-10"))));

            // when
            ResultActions result = mockMvc.perform(get(SOURCES_PATH).param("deviceId", VALID_UUID).with(jwt()));

            // then
            result.andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(content().json("""
                            {"sources":[{"source":"claude","lastSyncDate":"2026-12-14"},
                                        {"source":"codex","lastSyncDate":"2026-12-10"}]}""", JsonCompareMode.STRICT));
        }

        @Test
        @DisplayName("조회_기록없음_200과빈sources본문")
        void 조회_기록없음_200과빈sources본문() throws Exception {
            // given
            given(syncSourceService.findSources(any(Jwt.class), eq(new SyncSourceLookupRequest(VALID_UUID))))
                    .willReturn(new SyncSourcesResponse(List.of()));

            // when
            ResultActions result = mockMvc.perform(get(SOURCES_PATH).param("deviceId", VALID_UUID).with(jwt()));

            // then
            result.andExpect(status().isOk())
                    .andExpect(content().json("{\"sources\":[]}", JsonCompareMode.STRICT));
        }

        @Test
        @DisplayName("조회_deviceId없음_400과deviceId메시지")
        void 조회_deviceId없음_400과deviceId메시지() throws Exception {
            // given

            // when
            ResultActions result = mockMvc.perform(get(SOURCES_PATH).with(jwt()));

            // then
            result.andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.message").value("deviceId: deviceId must not be blank"));
            then(syncSourceService).shouldHaveNoInteractions();
        }

        @ParameterizedTest(name = "deviceId=\"{0}\"")
        @ValueSource(strings = {"not-a-uuid", "550e8400-e29b-41d4-a716-44665544000", "550e8400e29b41d4a716446655440000"})
        @DisplayName("조회_deviceId가UUID아님_400과deviceId메시지")
        void 조회_deviceId가UUID아님_400과deviceId메시지(String deviceId) throws Exception {
            // given: 검증이 빠지면 서비스의 UUID.fromString 에서 500 이 된다

            // when
            ResultActions result = mockMvc.perform(get(SOURCES_PATH).param("deviceId", deviceId).with(jwt()));

            // then
            result.andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.message").value("deviceId: deviceId must be a valid UUID"));
            then(syncSourceService).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("조회_deviceId빈값_400과deviceId메시지")
        void 조회_deviceId빈값_400과deviceId메시지() throws Exception {
            // given

            // when
            ResultActions result = mockMvc.perform(get(SOURCES_PATH).param("deviceId", "").with(jwt()));

            // then
            result.andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.message").value(containsString("deviceId")));
            then(syncSourceService).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("조회_미인증_401반환하고서비스미호출")
        void 조회_미인증_401반환하고서비스미호출() throws Exception {
            // given

            // when: /api/sync/sources 는 anyRequest().authenticated() 로 막힌다
            ResultActions result = mockMvc.perform(get(SOURCES_PATH).param("deviceId", VALID_UUID));

            // then
            result.andExpect(status().isUnauthorized());
            then(syncSourceService).shouldHaveNoInteractions();
        }
    }

    @Nested
    @DisplayName("sources 칸 본문 모양 경계")
    class SourcesShape {

        private static final String RECORD_JSON = """
                {"date":"2026-12-15","model":"claude-opus-4-1","inputTok":1,"outputTok":2,"cacheReadTok":3,"cacheCreateTok":4}""";

        private ResultActions postWithSources(String sourcesJson) throws Exception {
            String json = """
                    {"deviceId":"%s","records":[%s],"sources":%s}""".formatted(VALID_UUID, RECORD_JSON, sourcesJson);
            return mockMvc.perform(post(PATH).with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json));
        }

        private SyncRequest captured() {
            ArgumentCaptor<SyncRequest> captor = ArgumentCaptor.forClass(SyncRequest.class);
            then(syncOrchestrator).should().sync(any(Jwt.class), captor.capture());
            return captor.getValue();
        }

        @Test
        @DisplayName("동기화_sources가null_200이고빈목록전달")
        void 동기화_sources가null_200이고빈목록전달() throws Exception {
            // given

            // when
            ResultActions result = postWithSources("null");

            // then
            result.andExpect(status().isOk());
            assertThat(captured().sources()).isEmpty();
        }

        @Test
        @DisplayName("동기화_sources항목에모르는칸_무시하고200")
        void 동기화_sources항목에모르는칸_무시하고200() throws Exception {
            // given: 나중 CLI 가 항목에 칸을 더해도 지금 서버가 받아야 한다

            // when
            ResultActions result = postWithSources("""
                    [{"source":"claude","lastSyncDate":"2026-12-15","readAt":"2026-12-15T01:02:03Z"}]""");

            // then
            result.andExpect(status().isOk());
            assertThat(captured().sources()).containsExactly(new SyncSourceRequest("claude", "2026-12-15"));
        }

        @Test
        @DisplayName("동기화_sources항목값이숫자_문자열로받아200")
        void 동기화_sources항목값이숫자_문자열로받아200() throws Exception {
            // given: 타입이 어긋난 값도 400 없이 내려보내 서비스가 그 항목만 버리게 한다

            // when
            ResultActions result = postWithSources("""
                    [{"source":1,"lastSyncDate":20261215}]""");

            // then
            result.andExpect(status().isOk());
            assertThat(captured().sources()).containsExactly(new SyncSourceRequest("1", "20261215"));
        }

        @ParameterizedTest(name = "sources={0}")
        @ValueSource(strings = {"\"claude\"", "{\"source\":\"claude\"}", "[1]", "[\"claude\"]", "[[]]"})
        @DisplayName("동기화_sources가배열의객체모양아님_400MALFORMED_REQUEST")
        void 동기화_sources가배열의객체모양아님_400MALFORMED_REQUEST(String sourcesJson) throws Exception {
            // given: 칸의 모양 자체가 다르면 항목 단위로 거를 수 없다

            // when
            ResultActions result = postWithSources(sourcesJson);

            // then
            result.andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
            then(syncOrchestrator).shouldHaveNoInteractions();
        }
    }

    @Nested
    @DisplayName("GET /api/sync/sources 파라미터 경계")
    class FindSourcesParams {

        private static final String SOURCES_PATH = "/api/sync/sources";

        @Test
        @DisplayName("조회_deviceId대문자UUID_200")
        void 조회_deviceId대문자UUID_200() throws Exception {
            // given: POST /api/sync 의 deviceId 와 같은 형식을 받는다
            String upper = VALID_UUID.toUpperCase();
            given(syncSourceService.findSources(any(Jwt.class), eq(new SyncSourceLookupRequest(upper))))
                    .willReturn(new SyncSourcesResponse(List.of()));

            // when
            ResultActions result = mockMvc.perform(get(SOURCES_PATH).param("deviceId", upper).with(jwt()));

            // then
            result.andExpect(status().isOk());
        }

        @Test
        @DisplayName("조회_deviceId두번_400")
        void 조회_deviceId두번_400() throws Exception {
            // given

            // when
            ResultActions result = mockMvc.perform(get(SOURCES_PATH)
                    .param("deviceId", VALID_UUID, VALID_UUID).with(jwt()));

            // then
            result.andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
            then(syncSourceService).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("조회_POST로호출_405")
        void 조회_POST로호출_405() throws Exception {
            // given

            // when
            ResultActions result = mockMvc.perform(post(SOURCES_PATH).param("deviceId", VALID_UUID).with(jwt()));

            // then
            result.andExpect(status().isMethodNotAllowed());
            then(syncSourceService).shouldHaveNoInteractions();
        }
    }
}
