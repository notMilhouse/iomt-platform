# Web Dashboard Specification

## 1. Technology Stack & Tooling

- **Build Tool**: Vite 6+ with React 19 and TypeScript 5+ (`strict: true`).
- **Styling**: Tailwind CSS v3/v4 (clean single installation, no conflicting packages) + `lucide-react` icons.
- **Data Visualization**: `recharts` for interactive weight trend charts.
- **Server State & HTTP**: Typed `fetch` client (or TanStack Query) configured via `VITE_API_BASE_URL` (defaults to `/api` when served behind nginx proxy, or `http://localhost:8080/api` in Vite dev server with proxy rules).
- **Testing**: Vitest + React Testing Library + `@testing-library/jest-dom`.
- **Containerization**: Multi-stage `Dockerfile` (Node build → `nginx:alpine` serving static assets and reverse-proxying `/api/` and `/api/events/stream` to `hub-service:8080`).

---

## 2. Modular Directory Structure

```text
prod/app/web/weight-tracker-dashboard/
├── index.html
├── vite.config.ts
├── tsconfig.json
├── Dockerfile
├── nginx.conf
└── src/
    ├── main.tsx
    ├── App.tsx
    ├── types/
    │   └── api.ts                  # Typed DTOs matching HubService OpenAPI contract
    ├── api/
    │   ├── client.ts               # Base HTTP wrapper, AbortController, ProblemDetail parsing
    │   ├── profiles.ts             # Profile CRUD endpoints
    │   ├── embeddings.ts           # Photo enrollment upload, list, delete
    │   ├── measurements.ts         # List, manual create, delete
    │   └── events.ts               # EventSource (SSE) subscription helper
    ├── hooks/
    │   ├── useProfiles.ts
    │   ├── useMeasurements.ts
    │   ├── useEmbeddings.ts
    │   └── useLiveMeasurements.ts
    ├── utils/
    │   ├── units.ts                # Controlled kg <-> g formatting (precision-safe)
    │   └── dates.ts                # Safe Intl.DateTimeFormat helpers for measuredAt/recordedAt
    └── components/
        ├── common/
        │   ├── Modal.tsx           # Fixed backdrop, Escape close, role="dialog", aria-modal
        │   ├── ToastContainer.tsx  # Auto-dismissing success/error notifications
        │   ├── UnitSwitch.tsx      # Controlled accessible role="switch" (kg / g)
        │   └── ErrorBoundary.tsx
        ├── profiles/
        │   ├── ProfileToolbar.tsx  # Selector + New/Edit/Delete/Manage Faces actions
        │   ├── CreateProfileModal.tsx
        │   ├── EditProfileModal.tsx
        │   └── DeleteProfileModal.tsx
        ├── embeddings/
        │   ├── FaceEnrollmentModal.tsx  # Multi-file upload + optional browser webcam capture
        │   └── EmbeddingsPanel.tsx      # Shows enrolled count, model version, confidence, delete
        └── measurements/
            ├── KpiSummaryCards.tsx      # Latest weight, delta vs previous, min/max/avg, count
            ├── WeightTrendChart.tsx     # Recharts Line/Area chart over measuredAt + range selector
            ├── MeasurementsTable.tsx    # Semantic <table> sorted by measuredAt DESC, source badge
            ├── ManualMeasurementModal.tsx
            └── DeleteMeasurementModal.tsx
```

---

## 3. Feature & UX Specifications

### 3.1 Profile Management
- **Select Profile**: Accessible `<select>` listing all profiles with their enrolled face count badge (e.g., `Gabriel (3 faces)`). Switching profiles aborts in-flight measurement requests via `AbortController`.
- **Create Profile**: Name input (`required`, trimmed, `maxLength={100}`) + optional initial face photo(s). Creation runs sequentially:
  1. `POST /api/profiles` creates the profile and immediately refreshes the profile list and selects it.
  2. Each selected photo is uploaded individually to `POST /api/profiles/{id}/embeddings` with per-file progress and status (`Uploading...`, `Enrolled`, or specific error such as *"No face detected"* / *"Multiple faces detected"*). Partial photo failures never orphan or duplicate the profile.
- **Edit / Delete Profile**: Proper `<form onSubmit={(e) => { e.preventDefault(); ... }}>` handlers, pre-filled controlled inputs synced with the latest selected profile, and explicit confirmation modal before cascade deletion.

### 3.2 Photo Upload & Face Embedding Management
- **Multi-Photo Upload**: Supports selecting multiple files (`image/jpeg`, `image/png`, `image/webp`) with client-side size validation (`<= 10 MB`), thumbnail previews (`URL.createObjectURL` revoked on cleanup), and individual upload feedback.
- **Browser Webcam Capture (Optional Quick Enroll)**: Allows capturing a snapshot directly from the user's webcam via `navigator.mediaDevices.getUserMedia` and uploading it through the exact same `POST /api/profiles/{id}/embeddings` flow.
- **Enrolled Embeddings Panel**: Displays the list of active face embeddings for the selected profile (enrollment timestamp, detection confidence score, model version) and supports deleting individual embeddings (`DELETE /api/embeddings/{id}`). Recommended guidance hints users to enroll 3–5 photos across slight angles/lighting.

### 3.3 Weight Analytics & Measurements Table
- **Controlled Unit Toggle (`kg` / `g`)**: State owned at the page/hook level and persisted in `localStorage` (defaults to **`kg`**). Formats values cleanly (`78.65 kg` with `.toFixed(2)` or `78,650 g` with `Math.round(weightKg * 1000)`—no IEEE-754 precision artifacts).
- **KPI Summary Cards**: Latest measurement, delta from previous weigh-in (with directional indicator), period average, and min/max range.
- **Weight Trend Chart (`Recharts`)**: Responsive line/area chart plotted against `measuredAt` with time-range filters (`7D`, `30D`, `90D`, `All`) and hover tooltips showing formatted date, weight, and device source.
- **Measurements Table**:
  - Semantic `<table>` sorted chronologically by `measuredAt DESC` (with `recordedAt` available on tooltip/detail).
  - Displays date/time (`measuredAt`), formatted weight, source badge (`sim-webcam-01`, `esp32-scale-01`, or `manual`), match confidence/distance indicator for automated weigh-ins, and delete action.
  - Supports adding a manual weight entry (`POST /api/measurements`).

### 3.4 Real-Time Updates (SSE)
- Subscribes to `GET /api/events/stream` on mount with automatic reconnect backoff.
- When a `measurement.recorded` event arrives:
  - Displays a non-intrusive toast (e.g., *"New weigh-in recorded for Gabriel: 78.65 kg"*).
  - Automatically refreshes measurements and chart data if the event matches the currently selected profile.

---

## 4. Accessibility & Quality Standards

- Only one modal may be open at a time (managed via a discriminated union `activeModal` state).
- All modals render as centered `fixed inset-0 z-50` overlays with a semi-transparent backdrop, `role="dialog"`, `aria-modal="true"`, Escape-to-close, and keyboard-accessible `<button>` close icons.
- Granular loading states (`isLoadingProfiles`, `isLoadingMeasurements`, `isSubmitting`) prevent unrelated UI areas from flickering.
- All form inputs have explicit `<label htmlFor>` bindings; icon-only buttons have `aria-label`.
- Zero fallback mock data rendered in production UI; empty states and network errors display explicit, actionable UI states with a Retry button.
