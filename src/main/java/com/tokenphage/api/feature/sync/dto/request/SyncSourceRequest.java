package com.tokenphage.api.feature.sync.dto.request;

/**
 * 도구 하나의 마지막 sync 날짜. sync 요청의 sources 칸 항목이다.
 * <p>
 * 날짜가 문자열인 것은 없는 날짜 하나로 요청 전체가 400 이 되지 않게 하기 위해서다.
 * 항목 검사는 SyncSourceService 가 하나씩 한다.
 *
 * @param source       AI Agent 도구의 source 문자열 (예: "claude")
 * @param lastSyncDate 마지막 sync 날짜 (yyyy-MM-dd)
 */
public record SyncSourceRequest(String source, String lastSyncDate) {
}
