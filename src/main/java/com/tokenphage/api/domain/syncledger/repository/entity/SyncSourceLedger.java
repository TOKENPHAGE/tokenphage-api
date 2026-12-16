package com.tokenphage.api.domain.syncledger.repository.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 도구별 마지막 sync 날짜 원장 엔티티. 한 줄은 사용자·기기·AI Agent 도구 하나의 마지막 sync 날짜다.
 * <p>
 * 저장은 저장소의 upsert 쿼리로만 해서 setter 가 없다.
 * 앱 기동 때 ddl-auto validate 가 이 매핑과 V10 표를 대조한다.
 */
@Entity
@Table(name = "sync_source_ledger")
@IdClass(SyncSourceLedgerId.class)
@Getter @NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SyncSourceLedger {

    @Id
    @Column(name = "github_id")
    private Long githubId;

    @Id
    @Column(name = "device_id")
    private UUID deviceId;

    /** SyncSource 의 숫자 코드. */
    @Id
    @Column(name = "source_code")
    private Integer sourceCode;

    @Column(name = "last_sync_date", nullable = false)
    private LocalDate lastSyncDate;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
