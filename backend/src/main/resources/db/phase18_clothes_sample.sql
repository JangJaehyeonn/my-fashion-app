-- 샘플 옷장 표시 (FR-32, 2026-11-30)
--
-- 변경 요약: clothes에 nullable 컬럼 is_sample(샘플 옷장으로 만든 옷이면 TRUE)을 "추가"한다.
--           기존 행은 모두 직접 등록한 옷이므로 is_sample = FALSE로 백필한다 (코드는 NULL도 FALSE로 읽으므로 백필 전에도 동작은 같다).
--           기존 데이터는 지우거나 바꾸지 않는다.
--
-- 적용: 서버가 기동할 때 ddl-auto: update가 컬럼을 만든다. 이 스크립트는 배포 전에 미리 적용하거나 백필할 때 수동 실행한다. 모두 멱등.
--
-- 롤백: 옛 코드는 컬럼을 모르므로 그대로 둬도 된다. 다만 옛 코드에서는 샘플 옷이 일반 옷으로 보인다.

ALTER TABLE clothes ADD COLUMN IF NOT EXISTS is_sample BOOLEAN;

UPDATE clothes SET is_sample = FALSE WHERE is_sample IS NULL;

-- 사용자별 샘플 조회(옷장 안내 줄, 샘플 지우기)용 부분 인덱스
CREATE INDEX IF NOT EXISTS idx_clothes_user_sample ON clothes (user_id) WHERE is_sample = TRUE;

-- 검증: 샘플이 8벌이 아닌 사용자 수 (0이어야 함)
SELECT count(*) AS users_with_partial_samples
FROM (SELECT user_id FROM clothes WHERE is_sample = TRUE GROUP BY user_id HAVING count(*) <> 8) t;
