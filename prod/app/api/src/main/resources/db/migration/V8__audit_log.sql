-- Append-only enterprise audit log for compliance, governance, and change tracking

CREATE TABLE audit_log (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id UUID NOT NULL REFERENCES household (id) ON DELETE CASCADE,
    actor_id VARCHAR(128) NOT NULL,
    actor_role VARCHAR(32) NOT NULL DEFAULT 'USER',
    action VARCHAR(64) NOT NULL,
    resource_type VARCHAR(64) NOT NULL,
    resource_id VARCHAR(128),
    details_json TEXT NOT NULL DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_audit_log_household_time ON audit_log (household_id, created_at DESC);
CREATE INDEX idx_audit_log_household_action ON audit_log (household_id, action);
CREATE INDEX idx_audit_log_household_resource ON audit_log (household_id, resource_type, resource_id);
