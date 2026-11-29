-- Households, authenticated users, refresh tokens, and household scoping for profiles

CREATE TABLE household (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO household (id, name)
VALUES ('00000000-0000-0000-0000-000000000001', 'Default Household')
ON CONFLICT (id) DO NOTHING;

CREATE TABLE app_user (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id UUID NOT NULL REFERENCES household (id) ON DELETE CASCADE,
    email VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(20) NOT NULL CHECK (role IN ('ADMIN', 'MEMBER')),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_app_user_household_id ON app_user (household_id);

CREATE TABLE refresh_token (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    token_hash VARCHAR(128) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_refresh_token_user_id ON refresh_token (user_id);

ALTER TABLE profile ADD COLUMN household_id UUID;

UPDATE profile
SET household_id = '00000000-0000-0000-0000-000000000001'
WHERE household_id IS NULL;

ALTER TABLE profile ALTER COLUMN household_id SET NOT NULL;

ALTER TABLE profile
    ADD CONSTRAINT fk_profile_household
    FOREIGN KEY (household_id) REFERENCES household (id) ON DELETE CASCADE;

CREATE INDEX idx_profile_household_id ON profile (household_id);
