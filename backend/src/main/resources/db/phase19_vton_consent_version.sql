-- 가상 피팅 사진 전송 동의 버전 (FR-37, 2026-12-10)
--
-- 변경 요약: users에 nullable 컬럼 vton_consent_version(동의한 전송 안내문 버전)을 "추가"한다.
--           기존 행은 Hugging Face 전송 안내에 동의한 것이므로 값을 채우지 않고 NULL로 둔다 (백필 없음).
--           코드는 현재 버전('google-gemini-2026-12')과 같을 때만 동의로 보므로, 기존 동의자는 Google(Gemini API, 미국)
--           전송 안내에 다시 동의해야 피팅을 쓸 수 있다. vton_consent_at 등 기존 값은 지우거나 바꾸지 않는다.
--
-- 적용: 서버가 기동할 때 ddl-auto: update가 컬럼을 만든다. 이 스크립트는 배포 전에 미리 적용하고 싶을 때 수동 실행한다. 멱등.
--
-- 롤백: 옛 코드는 컬럼을 모르므로 그대로 둬도 된다. 다만 옛 코드는 vton_consent_at만 보므로 기존 동의자를 다시 동의한 것으로 본다.

ALTER TABLE users ADD COLUMN IF NOT EXISTS vton_consent_version VARCHAR(30);

-- 검증: 현재 버전에 동의한 사용자 수와, 다시 동의해야 하는(옛 동의만 있는) 사용자 수
SELECT count(*) FILTER (WHERE vton_consent_version = 'google-gemini-2026-12') AS current_vton_consents,
       count(*) FILTER (WHERE vton_consent_at IS NOT NULL
                          AND vton_consent_version IS DISTINCT FROM 'google-gemini-2026-12') AS outdated_vton_consents
FROM users;
