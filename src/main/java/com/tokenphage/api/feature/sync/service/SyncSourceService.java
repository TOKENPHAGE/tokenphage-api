package com.tokenphage.api.feature.sync.service;

import com.tokenphage.api.domain.syncledger.SyncSource;
import com.tokenphage.api.domain.syncledger.repository.SyncSourceLedgerRepository;
import com.tokenphage.api.feature.sync.dto.request.SyncRequest;
import com.tokenphage.api.feature.sync.dto.request.SyncSourceLookupRequest;
import com.tokenphage.api.feature.sync.dto.request.SyncSourceRequest;
import com.tokenphage.api.feature.sync.dto.response.SyncSourceResponse;
import com.tokenphage.api.feature.sync.dto.response.SyncSourcesResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class SyncSourceService {

    private static final Pattern DATE_PATTERN = Pattern.compile("^(\\d{4})-(\\d{2})-(\\d{2})$");

    private final SyncSourceLedgerRepository ledgerRepo;

    /**
     * sync 요청의 sources 항목을 하나씩 검사해 통과한 것만 원장에 덮어쓰고, 저장한 도구를 한 줄 로그로 남긴다.
     * <p>
     * 잘못된 항목(등록되지 않은 source, 없는 날짜, null)은 그 항목만 버린다.
     * 같은 source 가 두 번 오면 받은 순서대로 저장해 뒤 항목이 남는다.
     * 로그는 모든 항목을 저장한 뒤 받은 순서대로 남긴다. 저장 도중 실패하면 트랜잭션이 롤백되므로 남기지 않는다.
     *
     * @param jwt     JWT 토큰 (githubId 추출에 사용)
     * @param syncReq 동기화 요청 (deviceId, sources 포함. sources 는 null 불허)
     * @Since 2026-12-16
     */
    @Transactional
    public void saveSources(Jwt jwt, SyncRequest syncReq) {
        if (syncReq.sources().isEmpty()) {
            return;
        }
        Long githubId = Long.parseLong(jwt.getSubject());
        UUID deviceId = UUID.fromString(syncReq.deviceId());
        List<String> saved = new ArrayList<>();
        for (SyncSourceRequest sourceReq : syncReq.sources()) {
            if (sourceReq == null) {
                continue;
            }
            LocalDate lastSyncDate = validDateOf(sourceReq.lastSyncDate());
            SyncSource source = SyncSource.fromSourceName(sourceReq.source()).orElse(null);
            if (lastSyncDate == null || source == null) {
                continue;
            }
            ledgerRepo.upsertRecord(githubId, deviceId, source.getCode(), lastSyncDate);
            saved.add(source.getSourceName());
        }
        if (!saved.isEmpty()) {
            log.info("Sync sources saved: githubId={}, sources={}", githubId, saved);
        }
    }

    /**
     * 기기 하나의 도구별 마지막 sync 날짜를 조회한다.
     * <p>
     * 저장된 값을 그대로 돌려준다. 사용자·원장 행을 만들지 않는다.
     * 등록되지 않은 숫자 코드의 행은 응답에서 뺀다.
     *
     * @param jwt       JWT 토큰 (githubId 추출에 사용)
     * @param lookupReq 조회 요청 (deviceId 는 검증된 UUID 문자열)
     * @return 도구별 날짜 목록. 기록이 없으면 빈 목록
     * @Since 2026-12-15
     */
    @Transactional(readOnly = true)
    public SyncSourcesResponse findSources(Jwt jwt, SyncSourceLookupRequest lookupReq) {
        Long githubId = Long.parseLong(jwt.getSubject());
        UUID deviceId = UUID.fromString(lookupReq.deviceId());
        List<SyncSourceResponse> sources = ledgerRepo.findByGithubIdAndDeviceId(githubId, deviceId).stream()
                .flatMap(row -> SyncSource.fromCode(row.getSourceCode()).stream()
                        .map(source -> new SyncSourceResponse(source.getSourceName(), row.getLastSyncDate().toString())))
                .toList();
        return new SyncSourcesResponse(sources);
    }

    /** yyyy-MM-dd 형식이고 실제 있는 날짜면 그 날짜를, 아니면 null 을 돌려준다. PostgreSQL DATE 에 없는 0년도 거른다. */
    private LocalDate validDateOf(String value) {
        if (value == null) {
            return null;
        }
        Matcher m = DATE_PATTERN.matcher(value);
        if (!m.matches()) {
            return null;
        }
        int year = Integer.parseInt(m.group(1));
        int month = Integer.parseInt(m.group(2));
        int day = Integer.parseInt(m.group(3));
        if (year < 1 || month < 1 || month > 12 || !YearMonth.of(year, month).isValidDay(day)) {
            return null;
        }
        return LocalDate.of(year, month, day);
    }
}
