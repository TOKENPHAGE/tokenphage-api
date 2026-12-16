package com.tokenphage.api.feature.sync.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 도구별 마지막 sync 날짜 조회 요청. 쿼리 파라미터 deviceId 를 받는다.
 *
 * @param deviceId 기기 식별자 (UUID)
 */
public record SyncSourceLookupRequest(

    @NotBlank(message = "deviceId must not be blank")
    @Pattern(regexp = SyncRequest.DEVICE_ID_REGEX, message = "deviceId must be a valid UUID")
    String deviceId
) {
}
