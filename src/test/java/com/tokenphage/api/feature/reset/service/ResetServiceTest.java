package com.tokenphage.api.feature.reset.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import com.tokenphage.api.domain.runtime.repository.DailyAgentRuntimeRepository;
import com.tokenphage.api.domain.syncledger.repository.SyncSourceLedgerRepository;
import com.tokenphage.api.domain.token.repository.DailyTokenUsageRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** ResetService.resetUsage 의 토큰 삭제 동작(정상/경계/전파)을 검증한다. */
@ExtendWith(MockitoExtension.class)
@DisplayName("ResetService 단위 테스트")
class ResetServiceTest {

    @Mock
    private DailyTokenUsageRepository tokenRepo;

    @Mock
    private DailyAgentRuntimeRepository runtimeRepo;

    @Mock
    private SyncSourceLedgerRepository ledgerRepo;

    @InjectMocks
    private ResetService resetService;

    private static final Long GITHUB_ID = -12345L;

    @Nested
    @DisplayName("resetUsage 메서드")
    class ResetUsage {

        @Test
        @DisplayName("정상 초기화: 사용자의 토큰 사용량을 삭제한다")
        void 초기화_정상호출_토큰삭제() {
            // given
            given(tokenRepo.deleteAllByGithubId(GITHUB_ID)).willReturn(3);

            // when
            resetService.resetUsage(GITHUB_ID);

            // then
            then(tokenRepo).should().deleteAllByGithubId(GITHUB_ID);
        }

        @Test
        @DisplayName("정상 초기화: 사용자의 실행시간과 도구별 sync 날짜도 삭제한다")
        void 초기화_정상호출_실행시간과sync날짜삭제() {
            // given
            // sync 날짜가 남으면 재-sync 가 그 날짜부터만 보내 지운 과거 데이터가 돌아오지 않는다

            // when
            resetService.resetUsage(GITHUB_ID);

            // then
            then(runtimeRepo).should().deleteAllByGithubId(GITHUB_ID);
            then(ledgerRepo).should().deleteAllByGithubId(GITHUB_ID);
        }

        @Test
        @DisplayName("경계값: 삭제된 행이 0이어도 예외 없이 정상 동작한다")
        void 초기화_삭제행0_예외없음() {
            // given
            given(tokenRepo.deleteAllByGithubId(GITHUB_ID)).willReturn(0);

            // when / then
            assertThatCode(() -> resetService.resetUsage(GITHUB_ID)).doesNotThrowAnyException();
            then(tokenRepo).should().deleteAllByGithubId(GITHUB_ID);
        }

        @Test
        @DisplayName("실패 전파: 토큰 삭제가 예외를 던지면 그대로 전파된다")
        void 초기화_삭제예외_전파() {
            // given
            given(tokenRepo.deleteAllByGithubId(GITHUB_ID))
                    .willThrow(new RuntimeException("DB delete failed"));

            // when / then
            assertThatThrownBy(() -> resetService.resetUsage(GITHUB_ID))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessageContaining("DB delete failed");
            then(tokenRepo).should().deleteAllByGithubId(GITHUB_ID);
            then(ledgerRepo).shouldHaveNoInteractions();
        }
    }
}
