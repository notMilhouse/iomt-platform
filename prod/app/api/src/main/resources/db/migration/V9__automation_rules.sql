-- Automation rules engine: threshold conditions scoped to cluster/zone emitting alerts or MQTT actuator commands

CREATE TABLE automation_rule (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id UUID NOT NULL REFERENCES household (id) ON DELETE CASCADE,
    cluster_slug VARCHAR(64),
    name VARCHAR(120) NOT NULL,
    metric_type VARCHAR(48) NOT NULL,
    comparator VARCHAR(8) NOT NULL,
    threshold DOUBLE PRECISION NOT NULL,
    action_type VARCHAR(32) NOT NULL,
    action_target VARCHAR(256) NOT NULL,
    action_payload_json TEXT NOT NULL DEFAULT '{}',
    cooldown_seconds INT NOT NULL DEFAULT 60,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_automation_comparator CHECK (comparator IN ('GT', 'GTE', 'LT', 'LTE', 'EQ')),
    CONSTRAINT chk_automation_action_type CHECK (action_type IN ('ALERT', 'MQTT_COMMAND', 'WEBHOOK'))
);

CREATE INDEX idx_automation_rule_household_metric ON automation_rule (household_id, metric_type) WHERE enabled = TRUE;
