package com.tokenphage.api.feature.sync.dto.response;

/**
 * 도구 하나의 마지막 sync 날짜.
 *
 * @param source       AI Agent 도구의 source 문자열 (예: "claude")
 * @param lastSyncDate 마지막 sync 날짜 (yyyy-MM-dd)
 */
public record SyncSourceResponse(String source, String lastSyncDate) {
}
