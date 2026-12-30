-- Opt-in Cassandra / ScyllaDB schema for high-throughput IoMT telemetry
-- Activated when HubService runs with app.storage.timeseries=cassandra

CREATE KEYSPACE IF NOT EXISTS iomt_telemetry
    WITH replication = {'class': 'SimpleStrategy', 'replication_factor': 1};

CREATE TABLE IF NOT EXISTS iomt_telemetry.health_metrics_by_profile (
    profile_id       uuid,
    metric_type      text,
    measured_at      timestamp,
    id               uuid,
    cluster_id       uuid,
    source_device_id text,
    metric_value     double,
    unit             text,
    match_modality   text,
    match_confidence float,
    metadata_json    text,
    recorded_at      timestamp,
    PRIMARY KEY ((profile_id, metric_type), measured_at, id)
) WITH CLUSTERING ORDER BY (measured_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS iomt_telemetry.health_metrics_by_cluster (
    cluster_id       uuid,
    metric_type      text,
    measured_at      timestamp,
    id               uuid,
    profile_id       uuid,
    source_device_id text,
    metric_value     double,
    unit             text,
    match_modality   text,
    match_confidence float,
    metadata_json    text,
    recorded_at      timestamp,
    PRIMARY KEY ((cluster_id, metric_type), measured_at, id)
) WITH CLUSTERING ORDER BY (measured_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS iomt_telemetry.health_metrics_by_id (
    id               uuid PRIMARY KEY,
    profile_id       uuid,
    cluster_id       uuid,
    source_device_id text,
    metric_type      text,
    metric_value     double,
    unit             text,
    match_modality   text,
    match_confidence float,
    metadata_json    text,
    measured_at      timestamp,
    recorded_at      timestamp
);
