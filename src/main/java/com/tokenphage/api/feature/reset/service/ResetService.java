package com.tokenphage.api.feature.reset.service;

import com.tokenphage.api.domain.runtime.repository.DailyAgentRuntimeRepository;
import com.tokenphage.api.domain.syncledger.repository.SyncSourceLedgerRepository;
import com.tokenphage.api.domain.token.repository.DailyTokenUsageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 전체 초기화의 DB 쓰기(토큰 사용량·실행시간·도구별 sync 날짜 삭제)를 트랜잭션으로 수행하는 서비스. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResetService {

    private final DailyTokenUsageRepository tokenRepo;
    private final DailyAgentRuntimeRepository runtimeRepo;
    private final SyncSourceLedgerRepository ledgerRepo;

    /**
     * 사용자의 모든 토큰 사용량, 실행시간, 도구별 sync 날짜를 삭제한다.
     * <p>
     * 부분 삭제 후 재-sync로 인한 재오염을 방지하기 위해 세 표를 한 트랜잭션에서 지운다.
     * sync 날짜가 남으면 재-sync 가 그 날짜부터만 보내 지운 과거 데이터가 돌아오지 않는다.
     *
     * @param githubId 대상 사용자 (JWT sub에서 파생, null 불허)
     * @Since 2026-12-15
     */
    @Transactional
    public void resetUsage(Long githubId) {
        int deleted = tokenRepo.deleteAllByGithubId(githubId);
        int deletedRuntimes = runtimeRepo.deleteAllByGithubId(githubId);
        int deletedLedgers = ledgerRepo.deleteAllByGithubId(githubId);
        log.info("Reset usage: githubId={}, deletedRows={}, deletedRuntimeRows={}, deletedLedgerRows={}",
                githubId, deleted, deletedRuntimes, deletedLedgers);
    }
}
