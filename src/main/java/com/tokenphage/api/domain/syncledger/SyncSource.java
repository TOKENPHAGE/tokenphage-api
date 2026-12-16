package com.tokenphage.api.domain.syncledger;

import java.util.Optional;

/**
 * sync 원장에 기록하는 AI Agent 도구(source) 코드.
 * <p>
 * 숫자 코드는 {@code sync_source_ledger.source_code} 에 저장하고, 이름은 CLI 와 주고받는 source 문자열이다.
 * 둘 다 이미 쌓인 값과 맞물려 있어 바꾸지 않는다. 도구를 추가할 때는 새 숫자로 상수만 추가한다.
 */
public enum SyncSource {

    CLAUDE(1, "claude"),
    CODEX(2, "codex"),
    OPENCODE(3, "opencode"),
    ANTIGRAVITY(4, "agy");

    private final int code;
    private final String sourceName;

    SyncSource(int code, String sourceName) {
        this.code = code;
        this.sourceName = sourceName;
    }

    /**
     * DB 에 저장하는 숫자 코드를 반환한다.
     *
     * @return 숫자 코드 (예: 1)
     * @Since 2026-12-15
     */
    public int getCode() {
        return code;
    }

    /**
     * 요청·응답에 쓰이는 소문자 source 문자열을 반환한다.
     *
     * @return source 문자열 (예: "claude")
     * @Since 2026-12-15
     */
    public String getSourceName() {
        return sourceName;
    }

    /**
     * 숫자 코드에 해당하는 상수를 찾는다.
     *
     * @param code DB 에 저장된 숫자 코드 (null 허용)
     * @return 해당 상수. 등록되지 않은 코드나 null 이면 빈 값
     * @Since 2026-12-15
     */
    public static Optional<SyncSource> fromCode(Integer code) {
        for (SyncSource source : values()) {
            if (code != null && source.code == code) {
                return Optional.of(source);
            }
        }
        return Optional.empty();
    }

    /**
     * source 문자열에 해당하는 상수를 찾는다. 대소문자를 구분한다.
     *
     * @param sourceName 요청으로 받은 source 문자열 (null 허용)
     * @return 해당 상수. 등록되지 않은 문자열이나 null 이면 빈 값
     * @Since 2026-12-15
     */
    public static Optional<SyncSource> fromSourceName(String sourceName) {
        for (SyncSource source : values()) {
            if (source.sourceName.equals(sourceName)) {
                return Optional.of(source);
            }
        }
        return Optional.empty();
    }
}
