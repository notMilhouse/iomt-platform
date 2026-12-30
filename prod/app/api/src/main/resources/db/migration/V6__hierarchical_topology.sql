-- Hierarchical IoMT topology: arbitrary-depth zones and clusters (SITE -> BUILDING -> FLOOR -> WARD -> ROOM -> CLUSTER)
-- Uses both parent_id (referential integrity) and materialized path (fast subtree range scans via varchar_pattern_ops).

ALTER TABLE cluster
    ADD COLUMN parent_id UUID REFERENCES cluster (id) ON DELETE CASCADE,
    ADD COLUMN node_type VARCHAR(32) NOT NULL DEFAULT 'CLUSTER',
    ADD COLUMN path VARCHAR(512) NOT NULL DEFAULT '/';

-- Backfill existing flat clusters as root CLUSTER nodes with path '/<slug>'
UPDATE cluster
SET path = '/' || slug
WHERE path = '/';

CREATE INDEX idx_cluster_parent_id ON cluster (parent_id);
CREATE INDEX idx_cluster_node_type ON cluster (node_type);
CREATE INDEX idx_cluster_path_prefix ON cluster (path varchar_pattern_ops);

ALTER TABLE cluster
    ADD CONSTRAINT chk_cluster_node_type
    CHECK (node_type IN ('SITE', 'BUILDING', 'FLOOR', 'WARD', 'ROOM', 'CLUSTER'));
