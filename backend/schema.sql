-- ============================================================
-- Road Monitor RK — схема БД (PostgreSQL 15 + PostGIS 3.4)
-- ============================================================

CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS pgcrypto;  -- для gen_random_uuid()

-- ----------------------------------------------------------------
-- Пользователи системы
-- ----------------------------------------------------------------
CREATE TABLE users (
    id              BIGSERIAL PRIMARY KEY,
    iin             VARCHAR(12) UNIQUE,
    email           VARCHAR(255),
    phone           VARCHAR(20),
    full_name       VARCHAR(255),
    role            VARCHAR(20) NOT NULL CHECK (role IN ('citizen','inspector','lawyer','admin','contractor')),
    contractor_bin  VARCHAR(12),                          -- если role = contractor
    created_at      TIMESTAMPTZ DEFAULT NOW()
);
CREATE INDEX idx_users_role ON users(role);


-- ----------------------------------------------------------------
-- Договоры (импортируются из goszakup)
-- ----------------------------------------------------------------
CREATE TABLE contracts (
    id                BIGSERIAL PRIMARY KEY,
    gz_contract_id    BIGINT UNIQUE,                      -- ID из goszakup GraphQL
    contract_number   VARCHAR(100),
    sign_date         DATE NOT NULL,
    end_date          DATE,
    warranty_months   INT NOT NULL DEFAULT 36,            -- срок гарантии (по СНиП РК — 36 мес для асфальтобетона)
    warranty_until    DATE GENERATED ALWAYS AS
                        ((COALESCE(end_date, sign_date) + (warranty_months || ' months')::interval)::date) STORED,
    customer_bin      VARCHAR(12),
    customer_name     TEXT,
    supplier_bin      VARCHAR(12),
    supplier_name     TEXT,
    supplier_email    VARCHAR(255),
    supplier_phone    VARCHAR(50),
    total_sum         NUMERIC(18,2) NOT NULL DEFAULT 0,
    status            VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
                        CHECK (status IN ('ACTIVE','COMPLETED','TERMINATED')),
    resolution_days   INT DEFAULT 10,                     -- срок устранения дефектов (рабочих дней)
    raw_jsonb         JSONB,                              -- оригинал из goszakup
    created_at        TIMESTAMPTZ DEFAULT NOW(),
    updated_at        TIMESTAMPTZ DEFAULT NOW()
);
CREATE INDEX idx_contracts_warranty_until ON contracts(warranty_until);
CREATE INDEX idx_contracts_supplier_bin   ON contracts(supplier_bin);


-- ----------------------------------------------------------------
-- Участки дорог (полилинии)
-- ----------------------------------------------------------------
CREATE TABLE road_segments (
    id              BIGSERIAL PRIMARY KEY,
    contract_id     BIGINT REFERENCES contracts(id) ON DELETE CASCADE,
    street_name     VARCHAR(255) NOT NULL,
    from_landmark   VARCHAR(255),                          -- "от ул. X"
    to_landmark     VARCHAR(255),                          -- "до пр. Y"
    geom            GEOGRAPHY(LINESTRING, 4326) NOT NULL,
    length_m        INT,
    created_at      TIMESTAMPTZ DEFAULT NOW()
);
CREATE INDEX idx_segments_geom        ON road_segments USING GIST(geom);
CREATE INDEX idx_segments_contract_id ON road_segments(contract_id);


-- ----------------------------------------------------------------
-- Ямы / дефекты дорожного покрытия
-- ----------------------------------------------------------------
CREATE TABLE potholes (
    id              BIGSERIAL PRIMARY KEY,
    source          VARCHAR(20) NOT NULL CHECK (source IN ('2gis','citizen','inspector','eotinish')),
    external_id     VARCHAR(100),                          -- ID в исходной системе (для дедупликации)
    location        GEOGRAPHY(POINT, 4326) NOT NULL,
    reported_at     TIMESTAMPTZ DEFAULT NOW(),
    reporter_user_id BIGINT REFERENCES users(id),
    description     TEXT,
    photo_urls      TEXT[],
    severity        SMALLINT CHECK (severity BETWEEN 1 AND 5),
    status          VARCHAR(20) NOT NULL DEFAULT 'NEW'
                      CHECK (status IN ('NEW','VERIFIED','DUPLICATE','RESOLVED','REJECTED')),
    eotinish_reg_no VARCHAR(50),                          -- регистрационный № в eOtinish, если был отправлен
    UNIQUE (source, external_id)
);
CREATE INDEX idx_potholes_geom    ON potholes USING GIST(location);
CREATE INDEX idx_potholes_status  ON potholes(status);
CREATE INDEX idx_potholes_source  ON potholes(source);


-- ----------------------------------------------------------------
-- Гарантийные заявки подрядчику
-- ----------------------------------------------------------------
CREATE TABLE warranty_tickets (
    id                    BIGSERIAL PRIMARY KEY,
    pothole_id            BIGINT NOT NULL REFERENCES potholes(id),
    contract_id           BIGINT NOT NULL REFERENCES contracts(id),
    segment_id            BIGINT NOT NULL REFERENCES road_segments(id),
    created_at            TIMESTAMPTZ DEFAULT NOW(),
    deadline              TIMESTAMPTZ NOT NULL,
    status                VARCHAR(20) NOT NULL DEFAULT 'OPEN'
                            CHECK (status IN ('OPEN','IN_PROGRESS','RESOLVED','OVERDUE','CANCELLED')),
    assigned_inspector_id BIGINT REFERENCES users(id),
    resolved_at           TIMESTAMPTZ,
    resolution_proof_urls TEXT[],
    notes                 TEXT
);
CREATE INDEX idx_tickets_status      ON warranty_tickets(status);
CREATE INDEX idx_tickets_deadline    ON warranty_tickets(deadline);
CREATE INDEX idx_tickets_contract_id ON warranty_tickets(contract_id);


-- ----------------------------------------------------------------
-- Досудебные претензии (генерируются автоматически)
-- ----------------------------------------------------------------
CREATE TABLE pretrial_claims (
    id                    BIGSERIAL PRIMARY KEY,
    ticket_id             BIGINT NOT NULL REFERENCES warranty_tickets(id),
    claim_number          VARCHAR(50) UNIQUE NOT NULL,
    created_at            TIMESTAMPTZ DEFAULT NOW(),
    generated_pdf_url     TEXT,
    status                VARCHAR(20) NOT NULL DEFAULT 'DRAFT'
                            CHECK (status IN ('DRAFT','SIGNED','SENT','RESPONDED','IN_COURT','CLOSED')),
    assigned_lawyer_id    BIGINT REFERENCES users(id),
    amount_claimed        NUMERIC(18,2),
    sent_at               TIMESTAMPTZ,
    response_received_at  TIMESTAMPTZ
);
CREATE INDEX idx_claims_status ON pretrial_claims(status);


-- ----------------------------------------------------------------
-- Журнал уведомлений (для аудита)
-- ----------------------------------------------------------------
CREATE TABLE notifications_log (
    id          BIGSERIAL PRIMARY KEY,
    ticket_id   BIGINT REFERENCES warranty_tickets(id),
    channel     VARCHAR(20) NOT NULL,           -- email / telegram / eotinish / sms
    recipient   VARCHAR(255) NOT NULL,
    sent_at     TIMESTAMPTZ DEFAULT NOW(),
    delivered   BOOLEAN,
    response    TEXT
);


-- ----------------------------------------------------------------
-- Полезные представления
-- ----------------------------------------------------------------

-- Активные гарантийные участки со статами
CREATE VIEW v_active_warranties AS
SELECT
    c.id                AS contract_id,
    c.contract_number,
    c.supplier_name,
    c.total_sum,
    c.warranty_until,
    c.warranty_until - CURRENT_DATE AS days_left,
    COUNT(rs.id)        AS segments_count,
    SUM(rs.length_m)    AS total_length_m
FROM contracts c
LEFT JOIN road_segments rs ON rs.contract_id = c.id
WHERE c.warranty_until > CURRENT_DATE
GROUP BY c.id;


-- Сводный отчёт по подрядчикам
CREATE VIEW v_supplier_performance AS
SELECT
    c.supplier_bin,
    c.supplier_name,
    COUNT(DISTINCT c.id)                                       AS contracts_count,
    SUM(c.total_sum)                                           AS total_value,
    COUNT(DISTINCT wt.id) FILTER (WHERE wt.status = 'OVERDUE') AS overdue_tickets,
    COUNT(DISTINCT pc.id)                                      AS pretrial_claims_count
FROM contracts c
LEFT JOIN warranty_tickets wt ON wt.contract_id = c.id
LEFT JOIN pretrial_claims  pc ON pc.ticket_id = wt.id
GROUP BY c.supplier_bin, c.supplier_name;
