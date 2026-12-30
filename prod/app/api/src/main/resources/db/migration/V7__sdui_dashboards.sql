-- Server-Driven UI (SDUI) dashboard layout definitions scoped to household and optional cluster/vertical

CREATE TABLE dashboard_layout (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id UUID NOT NULL REFERENCES household (id) ON DELETE CASCADE,
    cluster_slug VARCHAR(64),
    slug VARCHAR(64) NOT NULL,
    title VARCHAR(120) NOT NULL,
    vertical VARCHAR(48) NOT NULL DEFAULT 'generic',
    schema_version VARCHAR(16) NOT NULL DEFAULT '1.0',
    version INT NOT NULL DEFAULT 1,
    layout_json TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_dashboard_layout_household_slug UNIQUE (household_id, slug)
);

CREATE INDEX idx_dashboard_layout_household_vertical ON dashboard_layout (household_id, vertical);
