package com.tokenphage.api.feature.sync.dto.response;

import java.util.List;

/**
 * 기기 하나의 도구별 마지막 sync 날짜 목록.
 *
 * @param sources 도구별 날짜. 기록이 없으면 빈 목록
 */
public record SyncSourcesResponse(List<SyncSourceResponse> sources) {
}
