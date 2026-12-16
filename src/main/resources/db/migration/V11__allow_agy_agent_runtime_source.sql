-- 실행시간 도구 허용 목록에 agy 추가. 목록을 넓히기만 하므로 이전 API 버전도 그대로 동작한다.
ALTER TABLE daily_agent_runtime DROP CONSTRAINT chk_dar_source;
ALTER TABLE daily_agent_runtime ADD CONSTRAINT chk_dar_source CHECK (source IN ('claude', 'codex', 'opencode', 'agy'));
