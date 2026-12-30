# Server-Driven UI (SDUI) Dashboard Contract (`v1.0`)

## 1. Purpose

To support heterogeneous verticals (**hospitals**, **factories**, **farms**) across **web** and **native mobile** clients without per-client frontend forks, dashboards are described as versioned JSON layout documents served by `HubService` (`/api/sdui/layouts`).

Clients implement a small registry of generic widget components (`KPI_CARD`, `TIME_SERIES_CHART`, `DEVICE_STATUS_GRID`, `ALERT_FEED`, `TOPOLOGY_TREE`, `ACTION_BUTTON`) and render whatever layout the server returns.

---

## 2. Layout Envelope Schema

```json
{
  "schemaVersion": "1.0",
  "slug": "hospital-ward-overview",
  "title": "Hospital Ward Overview",
  "vertical": "hospital-ward",
  "gridColumns": 12,
  "widgets": [
    {
      "id": "kpi-online",
      "type": "KPI_CARD",
      "title": "Online Modules",
      "span": 4,
      "dataSource": "/api/clusters/floor-3/subtree/devices",
      "config": { "aggregation": "countOnline" }
    },
    {
      "id": "chart-weight",
      "type": "TIME_SERIES_CHART",
      "title": "Floor 3 Weight Trend",
      "span": 8,
      "dataSource": "/api/clusters/floor-3/subtree/metrics?metricType=WEIGHT_KG",
      "config": { "metricType": "WEIGHT_KG", "unit": "kg", "chartType": "line" }
    }
  ]
}
```

---

## 3. REST Endpoints

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/sdui/layouts` | List all dashboard layouts in the authenticated household (optional `?vertical=`) |
| `GET` | `/api/sdui/layouts/{slug}` | Fetch a single layout spec for rendering |
| `POST` | `/api/sdui/layouts` | Create a new custom or vertical preset layout |
| `PUT` | `/api/sdui/layouts/{slug}` | Update layout title, vertical, scope, or JSON definition (increments `version`) |
| `DELETE` | `/api/sdui/layouts/{slug}` | Delete a layout |
