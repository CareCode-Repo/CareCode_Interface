-- 배치 작업 중복 실행 방지 잠금 (ShedLock). 서버가 여러 대여도 작업 하나는 한 대에서만 돈다.
CREATE TABLE TBL_SHEDLOCK (
    name       VARCHAR(64)  NOT NULL,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at  TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    locked_by  VARCHAR(255) NOT NULL,
    PRIMARY KEY (name)
);
