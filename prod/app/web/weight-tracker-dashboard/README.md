# Smart Scale Web Dashboard

React 19 + TypeScript + Vite 6 + Tailwind CSS web dashboard for managing biometric user profiles, enrolling reference face photos, viewing weight trend analytics, and receiving real-time weigh-in notifications via Server-Sent Events (SSE).

## Features

- **Profile Management**: Create, rename, switch, and cascade-delete profiles with enrolled face count indicators.
- **Biometric Face Enrollment**:
  - Drag-and-drop or multi-file upload (`image/jpeg`, `image/png`, `image/webp`, up to 10 MB) with client-side previews and per-photo server feedback.
  - Browser webcam snapshot capture (`getUserMedia`) posting directly to the HubService enrollment endpoint.
  - Active embeddings panel showing model version, detection confidence, enrollment timestamp, and individual deletion.
- **Weight Analytics & History**:
  - KPI summary cards (latest weight, change from previous weigh-in, period average, min/max range).
  - Interactive Recharts weight trend area chart with time-range filtering (`7D`, `30D`, `90D`, `All`).
  - Chronological measurements table (`measuredAt DESC`) with `recordedAt` tooltips, device source badges, match confidence indicators, manual weigh-in recording, and deletion.
  - Persistent `kg` / `g` unit switch.
- **Real-Time Updates**: Subscribes to `GET /api/events/stream` to display live weigh-in toasts and automatically refresh the active profile's analytics.

## Development

```bash
npm install
npm run dev
```

The Vite dev server runs on `http://localhost:3000` and proxies `/api` requests to `http://localhost:8080`. Override the API base URL with `VITE_API_BASE_URL` when needed.

## Scripts

- `npm run dev` — Start the Vite development server
- `npm run build` — Run TypeScript type-checking and build the production bundle into `dist/`
- `npm run preview` — Preview the production build locally
- `npm run test` — Run unit and component tests via Vitest
- `npm run typecheck` — Run `tsc --noEmit`

## Container Build

```bash
docker build -t smart-scale-dashboard .
```

The production container serves the compiled SPA via Nginx on port `80`, reverse-proxying `/api/` and `/api/events/stream` (with SSE buffering disabled) to `http://hub-service:8080`.
