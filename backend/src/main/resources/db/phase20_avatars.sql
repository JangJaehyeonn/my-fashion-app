-- 내 아바타 (FR-46, 2026-12-14)
--
-- 변경 요약: avatars 테이블을 "추가"한다. 후보 이미지 한 장이 한 행이고, 사용자가 고른 행만 selected = true다(사용자당 최대 1행).
--           키·몸무게는 프로필(users.height/weight)과 따로 이 행에 저장하고, 아바타를 지우면(DELETE /api/avatar) 선택을 해제하고
--           이 사용자의 모든 행에서 height_cm·weight_kg을 NULL로 바꾼다. users 프로필 값은 건드리지 않는다.
--           gender·age_group·shoulder·belly·hair·face_mood·skin_tone·build는 코드 문자열(DB 체크 제약 없음, clothes.category와 같은 방식).
--           모든 컬럼은 nullable. user_id는 FK가 없다(purchase_checks와 같음) — 회원 탈퇴가 행을 직접 지운다.
--           기존 테이블·데이터는 바꾸지 않는다. 옮겨 올 기존 아바타가 없어 백필은 없다.
--
-- 적용: 서버가 기동할 때 ddl-auto: update가 테이블·인덱스를 만든다. 이 스크립트는 배포 전에 미리 적용하고 싶을 때 수동 실행한다. 모두 멱등.
--
-- 롤백: 옛 코드는 이 테이블을 모르므로 그대로 둬도 된다. 옛 코드로 탈퇴한 사용자의 남은 행은 아래로 지운다:
--       DELETE FROM avatars a WHERE NOT EXISTS (SELECT 1 FROM users u WHERE u.id = a.user_id);

CREATE TABLE IF NOT EXISTS avatars (
    id          UUID PRIMARY KEY,
    user_id     UUID,
    image_key   VARCHAR(255),
    gender      VARCHAR(10),
    age_group   VARCHAR(10),
    height_cm   INTEGER,
    weight_kg   INTEGER,
    shoulder    VARCHAR(10),
    belly       VARCHAR(10),
    hair        VARCHAR(20),
    face_mood   VARCHAR(10),
    skin_tone   VARCHAR(10),
    build       VARCHAR(10),
    selected    BOOLEAN,
    created_at  TIMESTAMP(6) WITH TIME ZONE
);

-- 이름은 엔티티(Avatar)와 같아 Hibernate가 다시 만들지 않는다.
CREATE INDEX IF NOT EXISTS idx_avatars_user_selected ON avatars (user_id, selected);

-- 백필: 예전 버전에서 selected가 비어 있는 행이 있으면 선택 안 됨으로 채운다 (멱등)
UPDATE avatars SET selected = false WHERE selected IS NULL;

-- 검증: 아바타를 둘 이상 고른 사용자 수 (0이어야 함)
SELECT count(*) AS users_with_many_avatars FROM (
    SELECT user_id FROM avatars WHERE selected = true GROUP BY user_id HAVING count(*) > 1
) t;
