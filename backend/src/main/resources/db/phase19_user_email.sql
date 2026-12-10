-- 아이디 가입 이메일 인증 (FR-38, 2026-12-10)
--
-- 변경 요약: users에 nullable 컬럼 email_verified_at(TIMESTAMP)을 "추가"한다. email 컬럼은 이미 있다(OAuth 이메일용) —
--           없는 DB를 위해 IF NOT EXISTS로 같이 둔다. 아이디 가입자 사이에서 인증된 이메일이 한 계정에만 연결되도록
--           부분 unique 인덱스(lower(email), provider = 'local' AND email_verified_at IS NOT NULL)를 만든다.
--           기존 사용자는 email_verified_at이 NULL(미인증)로 남으며, 기존 데이터는 지우거나 바꾸지 않는다.
--           Google·카카오 사용자의 email은 인덱스 조건(provider = 'local')에 걸리지 않아 영향이 없다.
--
-- 적용: 서버가 기동할 때 ddl-auto: update가 컬럼을, UserSchemaPatch가 인덱스를 만든다. 이 스크립트는 배포 전에
--       미리 적용하거나 확인하고 싶을 때 수동 실행한다. 모두 멱등.
--
-- 롤백: 옛 코드는 email_verified_at을 모르므로 그대로 둬도 된다. 인덱스도 옛 코드의 동작을 막지 않는다
--       (옛 코드는 local 사용자의 email을 쓰지 않음).

ALTER TABLE users ADD COLUMN IF NOT EXISTS email VARCHAR(255);
ALTER TABLE users ADD COLUMN IF NOT EXISTS email_verified_at TIMESTAMP(6);

CREATE UNIQUE INDEX IF NOT EXISTS uk_users_local_verified_email
    ON users (lower(email)) WHERE provider = 'local' AND email_verified_at IS NOT NULL;

-- 백필: 없음 (NULL = 이메일 미인증. 기존 아이디 가입자는 앱이 로그인 직후 등록을 안내한다).
-- 검증: 이메일을 인증한 OAuth 사용자 수 (0이어야 함)
SELECT count(*) AS oauth_rows_with_verified_email FROM users WHERE provider <> 'local' AND email_verified_at IS NOT NULL;
