package com.tokenphage.api.domain.syncledger.repository.entity;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/** sync_source_ledger 복합키(@IdClass) 클래스. */
public class SyncSourceLedgerId implements Serializable {
    private Long githubId;
    private UUID deviceId;
    private Integer sourceCode;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SyncSourceLedgerId that)) {
            return false;
        }
        return Objects.equals(githubId, that.githubId) &&
               Objects.equals(deviceId, that.deviceId) &&
               Objects.equals(sourceCode, that.sourceCode);
    }

    @Override
    public int hashCode() {
        return Objects.hash(githubId, deviceId, sourceCode);
    }
}
