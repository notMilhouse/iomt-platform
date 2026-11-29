# Phase 4 Plan: Web Dashboard Modernization & Feature Expansion

**Reference Specs**: [01-orchestration-and-contracts.md](../specs/01-orchestration-and-contracts.md), [05-web-dashboard.md](../specs/05-web-dashboard.md)

## Objective

Modernize `weight-tracker-dashboard` to Vite + React 19 + TypeScript + Tailwind CSS with modular architecture, seamless multi-photo and webcam face enrollment, enrolled embedding management, Recharts weight analytics, real-time SSE updates, and containerized deployment.

---

## Task Checklist

### 4.1 Vite + TypeScript Project Modernization
- [ ] **T4.1.1**: Migrate `prod/app/web/weight-tracker-dashboard/` from CRA to Vite 6 + TypeScript (`strict: true`), clean Tailwind CSS config, `lucide-react`, `recharts`, and Vitest + React Testing Library.
- [ ] **T4.1.2**: Configure `vite.config.ts` with dev server proxy (`/api` → `http://localhost:8080`) and `VITE_API_BASE_URL` environment support.
- [ ] **T4.1.3**: Define strict TypeScript interfaces in `src/types/api.ts` matching `HubService` OpenAPI DTOs (`ProfileResponse`, `EmbeddingResponse`, `MeasurementResponse`, `ProblemDetail`, `SseMeasurementEvent`).

### 4.2 Typed API Client & State Hooks
- [ ] **T4.2.1**: Implement `src/api/client.ts` with consistent JSON/multipart header handling, `AbortController` support, and RFC 7807 `ProblemDetail` error normalization.
- [ ] **T4.2.2**: Implement modular endpoint clients (`src/api/profiles.ts`, `src/api/embeddings.ts`, `src/api/measurements.ts`, `src/api/events.ts`).
- [ ] **T4.2.3**: Implement custom hooks (`useProfiles`, `useMeasurements`, `useEmbeddings`, `useLiveMeasurements`) with isolated loading states and cancellation on profile switch.
- [ ] **T4.2.4**: Implement precision-safe `src/utils/units.ts` (`kg` / `g` formatting with `.toFixed(2)` and integer grams) and `src/utils/dates.ts` (`Intl.DateTimeFormat` with invalid-date guards).

### 4.3 Shared Accessible UI Primitives
- [ ] **T4.3.1**: Build `Modal.tsx` (centered `fixed inset-0 z-50`, backdrop click & Escape-to-close, `role="dialog"`, `aria-modal="true"`, accessible close button) and manage active modal via a single discriminated union state.
- [ ] **T4.3.2**: Build `UnitSwitch.tsx` (controlled `role="switch"`, persisted in `localStorage`, defaulting to `kg`), `ToastContainer.tsx` (auto-dismissing notifications), and `ErrorBoundary.tsx`.

### 4.4 Profile, Face Enrollment & Embedding Management UI
- [ ] **T4.4.1**: Build `ProfileToolbar.tsx`, `CreateProfileModal.tsx`, `EditProfileModal.tsx`, and `DeleteProfileModal.tsx` with proper `<form onSubmit>` handlers, trimmed `maxLength={100}` validation, and sequential profile-then-photo creation flow.
- [ ] **T4.4.2**: Build `FaceEnrollmentModal.tsx` supporting:
  - Drag-and-drop / multi-file image picker (MIME & `<= 10 MB` validation, thumbnail previews with memory cleanup).
  - Browser webcam capture tab (`getUserMedia` snapshot) posting directly to `POST /api/profiles/{id}/embeddings`.
  - Per-photo upload status (`Uploading`, `Enrolled`, or specific `422` feedback like *"No face detected"* / *"Multiple faces detected"*).
- [ ] **T4.4.3**: Build `EmbeddingsPanel.tsx` displaying enrolled face count, model version, detection confidence, enrollment timestamp, and individual delete action (`DELETE /api/embeddings/{id}`).

### 4.5 Weight Analytics, Table & Real-Time SSE Updates
- [ ] **T4.5.1**: Build `KpiSummaryCards.tsx` (latest weight, delta from previous weigh-in, period average, min/max, total count).
- [ ] **T4.5.2**: Build `WeightTrendChart.tsx` using `recharts` (`ResponsiveContainer`, `AreaChart`/`LineChart`, time-range filter `7D`/`30D`/`90D`/`All`, rich hover tooltip).
- [ ] **T4.5.3**: Build `MeasurementsTable.tsx` (semantic `<table>`, sorted by `measuredAt DESC`, `recordedAt` tooltip, device source badge, match confidence indicator, delete confirmation modal) and `ManualMeasurementModal.tsx` (`POST /api/measurements`).
- [ ] **T4.5.4**: Wire `useLiveMeasurements` SSE subscription so new automated weigh-ins trigger a toast and automatically refresh the active profile's KPIs, chart, and table.

### 4.6 Containerization & Testing
- [ ] **T4.6.1**: Add multi-stage `Dockerfile` + `nginx.conf` (serving static build and proxying `/api/` + SSE `/api/events/stream` with buffering disabled) and add `web-dashboard` service to root `docker-compose.yml` on port `3000`.
- [ ] **T4.6.2**: Write Vitest + React Testing Library tests covering unit formatting (`kg`/`g`), date formatting, profile CRUD modals, photo enrollment error rendering, and controlled `UnitSwitch` state persistence.

---

## Exit Criteria

- `npm run build` and `npm test` pass with zero TypeScript or test errors.
- Full end-to-end demo works in browser at `http://localhost:3000`: create profile → enroll photos (file upload or webcam) → trigger Python webcam edge client → watch toast, chart, and table update live.
