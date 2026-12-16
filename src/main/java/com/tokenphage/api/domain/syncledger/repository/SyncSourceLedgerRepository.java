package com.tokenphage.api.domain.syncledger.repository;

import com.tokenphage.api.domain.syncledger.repository.entity.SyncSourceLedger;
import com.tokenphage.api.domain.syncledger.repository.entity.SyncSourceLedgerId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface SyncSourceLedgerRepository extends JpaRepository<SyncSourceLedger, SyncSourceLedgerId> {

    /**
     * 도구 하나의 마지막 sync 날짜를 저장한다. 같은 키가 이미 있으면 새 날짜와 갱신 시각으로 덮어쓴다.
     * <p>
     * 날짜가 낮아져도 덮어쓴다. 잘못 높게 저장된 날짜를 CLI 가 고칠 수 있어야 하기 때문이다.
     * 수동 sync 와 오토싱크가 겹쳐도 실패하지 않도록 ON CONFLICT 한 문장으로 처리한다.
     *
     * @param githubId     대상 사용자 (null 불허)
     * @param deviceId     기기 식별자 (null 불허)
     * @param sourceCode   SyncSource 의 숫자 코드
     * @param lastSyncDate 마지막 sync 날짜 (null 불허)
     * @Since 2026-12-15
     */
    @Modifying
    @Query("""
        INSERT INTO SyncSourceLedger (githubId, deviceId, sourceCode, lastSyncDate, createdAt, updatedAt)
        VALUES (:githubId, :deviceId, :sourceCode, :lastSyncDate, instant, instant)
        ON CONFLICT (githubId, deviceId, sourceCode)
        DO UPDATE SET lastSyncDate = excluded.lastSyncDate, updatedAt = instant
        """)
    void upsertRecord(
        @Param("githubId")     Long githubId,
        @Param("deviceId")     UUID deviceId,
        @Param("sourceCode")   int sourceCode,
        @Param("lastSyncDate") LocalDate lastSyncDate
    );

    /**
     * 사용자의 기기 하나에 기록된 도구별 마지막 sync 날짜를 조회한다.
     *
     * @param githubId 대상 사용자 (null 불허)
     * @param deviceId 기기 식별자 (null 불허)
     * @return 그 기기의 원장 행 목록. 없으면 빈 목록
     * @Since 2026-12-15
     */
    List<SyncSourceLedger> findByGithubIdAndDeviceId(Long githubId, UUID deviceId);

    /**
     * 특정 사용자의 모든 기기 원장 행을 삭제한다.
     * <p>
     * PK 가 github_id 선두라 인덱스로 찾는다.
     * 벌크 DELETE 전에 영속성 컨텍스트를 flush 하고, 끝나면 1차 캐시를 비운다.
     *
     * @param githubId 대상 사용자 (JWT sub에서 파생, null 불허)
     * @return 삭제된 행 수
     * @Since 2026-12-15
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM SyncSourceLedger l WHERE l.githubId = :githubId")
    int deleteAllByGithubId(@Param("githubId") Long githubId);
}
