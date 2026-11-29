import { render, screen, waitFor, within, fireEvent } from '@testing-library/react';
import App from './App';

function jsonResponse(data, status = 200) {
  return Promise.resolve({
    ok: status >= 200 && status < 300,
    status,
    statusText: status === 200 ? 'OK' : 'Error',
    json: async () => data,
    text: async () => (typeof data === 'string' ? data : JSON.stringify(data)),
  });
}

function emptyResponse(status = 204) {
  return Promise.resolve({
    ok: status >= 200 && status < 300,
    status,
    statusText: 'No Content',
    json: async () => null,
    text: async () => '',
  });
}

describe('Smart Scale PoC Dashboard', () => {
  let originalFetch;

  beforeEach(() => {
    originalFetch = global.fetch;
    global.fetch = jest.fn();
  });

  afterEach(() => {
    global.fetch = originalFetch;
    jest.restoreAllMocks();
  });

  test('renders dashboard header and empty state when no profiles exist', async () => {
    global.fetch.mockImplementation((url) => {
      if (url === 'http://localhost:8080/api/profiles') {
        return jsonResponse([]);
      }
      throw new Error(`Unexpected fetch: ${url}`);
    });

    render(<App />);

    expect(screen.getByText('Smart Scale PoC Dashboard')).toBeInTheDocument();
    expect(
      await screen.findByText('No profiles yet. Create your first profile to get started!')
    ).toBeInTheDocument();
    expect(global.fetch).toHaveBeenCalledWith(
      'http://localhost:8080/api/profiles',
      expect.objectContaining({
        headers: expect.objectContaining({ Accept: 'application/json' }),
      })
    );
  });

  test('loads profiles, sorts measurements descending by measuredAt, and toggles kg/g without float artifacts', async () => {
    const profiles = [
      { id: 'prof-1', name: 'Alice' },
      { id: 'prof-2', name: 'Bob' },
    ];
    const olderDate = new Date(2025, 4, 10, 8, 15).toISOString();
    const newerDate = new Date(2025, 4, 12, 14, 30).toISOString();
    const recordedAt = new Date(2025, 4, 13, 9, 0).toISOString();

    const measurements = [
      {
        id: 'm-1',
        profileId: 'prof-1',
        value: 0.29,
        measuredAt: olderDate,
        recordedAt,
      },
      {
        id: 'm-2',
        profileId: 'prof-1',
        value: 72.14,
        measuredAt: newerDate,
        recordedAt,
      },
      {
        id: 'm-3',
        profileId: 'prof-1',
        value: 50.2,
        measuredAt: 'not-a-date',
        recordedAt,
      },
    ];

    global.fetch.mockImplementation((url) => {
      if (url === 'http://localhost:8080/api/profiles') {
        return jsonResponse(profiles);
      }
      if (url === 'http://localhost:8080/api/measurements/by-profile/prof-1') {
        return jsonResponse(measurements);
      }
      throw new Error(`Unexpected fetch: ${url}`);
    });

    render(<App />);

    const select = await screen.findByLabelText('Select profile');
    await waitFor(() => {
      expect(screen.getByRole('option', { name: 'Alice' })).toBeInTheDocument();
    });

    fireEvent.change(select, { target: { value: 'prof-1' } });

    expect(await screen.findByText('72.14 kg')).toBeInTheDocument();
    expect(screen.getByText('0.29 kg')).toBeInTheDocument();
    expect(screen.getByText('50.20 kg')).toBeInTheDocument();

    // Verify measuredAt is formatted (not recordedAt) and sorted descending
    const dateElements = screen.getAllByText(/(\d{2}\/\d{2}\/\d{4} - \d{2}:\d{2}|—)/);
    expect(dateElements.map((el) => el.textContent)).toEqual([
      '12/05/2025 - 14:30',
      '10/05/2025 - 08:15',
      '—',
    ]);

    // Toggle kg -> g and check clean integer formatting without floating-point drift
    const unitSwitch = screen.getByRole('switch', { name: 'Toggle weight unit' });
    expect(unitSwitch).toHaveAttribute('aria-checked', 'true');
    fireEvent.click(unitSwitch);

    expect(unitSwitch).toHaveAttribute('aria-checked', 'false');
    expect(screen.getByText('72140 g')).toBeInTheDocument();
    expect(screen.getByText('290 g')).toBeInTheDocument();
    expect(screen.getByText('50200 g')).toBeInTheDocument();

    // Deselect and reselect profile to verify controlled Switch stays in sync
    fireEvent.change(select, { target: { value: '' } });
    expect(screen.queryByRole('switch', { name: 'Toggle weight unit' })).not.toBeInTheDocument();

    fireEvent.change(select, { target: { value: 'prof-1' } });
    expect(await screen.findByText('72140 g')).toBeInTheDocument();
    expect(screen.getByRole('switch', { name: 'Toggle weight unit' })).toHaveAttribute(
      'aria-checked',
      'false'
    );
  });

  test('creates profile, refreshes & selects it, then uploads photos sequentially to /api/embeddings', async () => {
    const callOrder = [];
    const uploadedEntries = [];
    let currentProfiles = [];

    global.fetch.mockImplementation((url, options = {}) => {
      const method = options.method || 'GET';
      callOrder.push(`${method} ${url}`);

      if (method === 'GET' && url === 'http://localhost:8080/api/profiles') {
        return jsonResponse(currentProfiles);
      }
      if (method === 'POST' && url === 'http://localhost:8080/api/profiles') {
        const payload = JSON.parse(options.body);
        expect(payload).toEqual({ name: 'Maria Silva' });
        expect(options.headers['Content-Type']).toBe('application/json');
        const created = { id: 'prof-new', name: payload.name };
        currentProfiles = [created];
        return jsonResponse(created, 201);
      }
      if (method === 'GET' && url === 'http://localhost:8080/api/measurements/by-profile/prof-new') {
        return jsonResponse([]);
      }
      if (method === 'POST' && url === 'http://localhost:8080/api/embeddings') {
        expect(options.body).toBeInstanceOf(FormData);
        expect(options.headers['Content-Type']).toBeUndefined();
        uploadedEntries.push({
          profileId: options.body.get('profileId'),
          imageName: options.body.get('image').name,
          imageCount: options.body.getAll('image').length,
        });
        return jsonResponse({ id: `emb-${uploadedEntries.length}` }, 201);
      }
      throw new Error(`Unexpected fetch: ${method} ${url}`);
    });

    render(<App />);

    await screen.findByText('No profiles yet. Create your first profile to get started!');

    fireEvent.click(screen.getByRole('button', { name: /New Profile/i }));
    const dialog = screen.getByRole('dialog', { name: 'New Profile' });

    const nameInput = within(dialog).getByLabelText('Full name');
    fireEvent.change(nameInput, { target: { value: '  Maria Silva  ' } });

    const file1 = new File(['img-1'], 'front.jpg', { type: 'image/jpeg' });
    const file2 = new File(['img-2'], 'side.jpg', { type: 'image/jpeg' });
    const fileInput = within(dialog).getByLabelText('Profile images');
    fireEvent.change(fileInput, { target: { files: [file1, file2] } });

    expect(within(dialog).getByText('2 image(s) selected')).toBeInTheDocument();

    fireEvent.click(within(dialog).getByRole('button', { name: 'Create Profile' }));

    await waitFor(() => {
      expect(screen.getByRole('status')).toHaveTextContent('Profile created successfully!');
    });

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(screen.getByLabelText('Select profile')).toHaveValue('prof-new');

    expect(uploadedEntries).toEqual([
      { profileId: 'prof-new', imageName: 'front.jpg', imageCount: 1 },
      { profileId: 'prof-new', imageName: 'side.jpg', imageCount: 1 },
    ]);

    const postProfileIdx = callOrder.indexOf('POST http://localhost:8080/api/profiles');
    const refreshProfilesIdx = callOrder.indexOf(
      'GET http://localhost:8080/api/profiles',
      postProfileIdx + 1
    );
    const firstUploadIdx = callOrder.indexOf('POST http://localhost:8080/api/embeddings');
    expect(postProfileIdx).toBeGreaterThan(-1);
    expect(refreshProfilesIdx).toBeGreaterThan(postProfileIdx);
    expect(firstUploadIdx).toBeGreaterThan(refreshProfilesIdx);
  });

  test('validates edit profile name and awaits delete measurement before closing modal', async () => {
    const profiles = [{ id: 'prof-1', name: 'Carlos' }];
    let measurements = [
      {
        id: 'm-10',
        profileId: 'prof-1',
        value: 68.5,
        measuredAt: new Date(2025, 5, 1, 10, 0).toISOString(),
        recordedAt: new Date(2025, 5, 1, 10, 1).toISOString(),
      },
    ];

    let resolveDelete;
    const deletePromise = new Promise((resolve) => {
      resolveDelete = resolve;
    });

    global.fetch.mockImplementation((url, options = {}) => {
      const method = options.method || 'GET';
      if (method === 'GET' && url === 'http://localhost:8080/api/profiles') {
        return jsonResponse(profiles);
      }
      if (method === 'GET' && url === 'http://localhost:8080/api/measurements/by-profile/prof-1') {
        return jsonResponse(measurements);
      }
      if (method === 'DELETE' && url === 'http://localhost:8080/api/measurements/m-10') {
        expect(options.headers['Content-Type']).toBeUndefined();
        measurements = [];
        return deletePromise;
      }
      throw new Error(`Unexpected fetch: ${method} ${url}`);
    });

    render(<App />);

    const select = await screen.findByLabelText('Select profile');
    await waitFor(() => {
      expect(screen.getByRole('option', { name: 'Carlos' })).toBeInTheDocument();
    });
    fireEvent.change(select, { target: { value: 'prof-1' } });
    expect(await screen.findByText('68.50 kg')).toBeInTheDocument();

    // Edit Profile syncs name and validates > 100 chars
    fireEvent.click(screen.getByRole('button', { name: 'Edit Profile' }));
    const editDialog = screen.getByRole('dialog', { name: 'Edit Profile' });
    const editInput = within(editDialog).getByLabelText('Full name');
    expect(editInput).toHaveValue('Carlos');

    fireEvent.change(editInput, { target: { value: 'a'.repeat(101) } });
    fireEvent.click(within(editDialog).getByRole('button', { name: 'Save Changes' }));
    expect(screen.getByRole('alert')).toHaveTextContent(
      'Profile name must be 100 characters or fewer.'
    );

    // Escape closes active modal
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();

    // Delete Measurement awaits DELETE before closing modal
    fireEvent.click(screen.getByRole('button', { name: 'Delete measurement' }));
    const deleteDialog = screen.getByRole('dialog', { name: 'Delete Measurement' });
    fireEvent.click(within(deleteDialog).getByRole('button', { name: 'Delete' }));

    expect(screen.getByRole('dialog', { name: 'Delete Measurement' })).toBeInTheDocument();

    resolveDelete(await emptyResponse(204));

    await waitFor(() => {
      expect(screen.queryByRole('dialog', { name: 'Delete Measurement' })).not.toBeInTheDocument();
    });
    expect(await screen.findByText('No measurements yet.')).toBeInTheDocument();
  });

  test('clears selected files when Add Photos modal is closed', async () => {
    global.fetch.mockImplementation((url) => {
      if (url === 'http://localhost:8080/api/profiles') {
        return jsonResponse([{ id: 'prof-1', name: 'Ana' }]);
      }
      if (url === 'http://localhost:8080/api/measurements/by-profile/prof-1') {
        return jsonResponse([]);
      }
      throw new Error(`Unexpected fetch: ${url}`);
    });

    render(<App />);

    const select = await screen.findByLabelText('Select profile');
    await waitFor(() => {
      expect(screen.getByRole('option', { name: 'Ana' })).toBeInTheDocument();
    });
    fireEvent.change(select, { target: { value: 'prof-1' } });
    await screen.findByText('No measurements yet.');

    fireEvent.click(screen.getByRole('button', { name: 'Add images' }));
    const dialog = screen.getByRole('dialog', { name: 'Add Photos' });
    const fileInput = within(dialog).getByLabelText('Additional profile images');
    const file = new File(['data'], 'photo.png', { type: 'image/png' });
    fireEvent.change(fileInput, { target: { files: [file] } });
    expect(within(dialog).getByText('1 image(s) selected')).toBeInTheDocument();

    fireEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Add images' }));
    const reopenedDialog = screen.getByRole('dialog', { name: 'Add Photos' });
    expect(within(reopenedDialog).getByText('Select images')).toBeInTheDocument();
  });

  test('keeps created profile selected and avoids duplication when a photo upload fails', async () => {
    const consoleErrorSpy = jest.spyOn(console, 'error').mockImplementation(() => {});
    let currentProfiles = [];
    let createProfileCalls = 0;

    global.fetch.mockImplementation((url, options = {}) => {
      const method = options.method || 'GET';
      if (method === 'GET' && url === 'http://localhost:8080/api/profiles') {
        return jsonResponse(currentProfiles);
      }
      if (method === 'POST' && url === 'http://localhost:8080/api/profiles') {
        createProfileCalls += 1;
        const created = { id: 'prof-42', name: 'Lucas' };
        currentProfiles = [created];
        return jsonResponse(created, 201);
      }
      if (method === 'GET' && url === 'http://localhost:8080/api/measurements/by-profile/prof-42') {
        return jsonResponse([]);
      }
      if (method === 'POST' && url === 'http://localhost:8080/api/embeddings') {
        return jsonResponse('Embedding extraction failed', 500);
      }
      throw new Error(`Unexpected fetch: ${method} ${url}`);
    });

    render(<App />);
    await screen.findByText('No profiles yet. Create your first profile to get started!');

    fireEvent.click(screen.getByRole('button', { name: /New Profile/i }));
    const dialog = screen.getByRole('dialog', { name: 'New Profile' });
    fireEvent.change(within(dialog).getByLabelText('Full name'), {
      target: { value: 'Lucas' },
    });
    const file = new File(['img'], 'face.jpg', { type: 'image/jpeg' });
    fireEvent.change(within(dialog).getByLabelText('Profile images'), {
      target: { files: [file] },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Create Profile' }));

    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent(
        'Profile created, but failed to upload images: Embedding extraction failed'
      );
    });
    expect(createProfileCalls).toBe(1);
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(screen.getByLabelText('Select profile')).toHaveValue('prof-42');
    consoleErrorSpy.mockRestore();
  });

  test('aborts stale measurement requests when switching profiles rapidly', async () => {
    const profiles = [
      { id: 'prof-1', name: 'Alice' },
      { id: 'prof-2', name: 'Bob' },
    ];
    let firstSignal;

    global.fetch.mockImplementation((url, options = {}) => {
      if (url === 'http://localhost:8080/api/profiles') {
        return jsonResponse(profiles);
      }
      if (url === 'http://localhost:8080/api/measurements/by-profile/prof-1') {
        firstSignal = options.signal;
        return new Promise((resolve, reject) => {
          options.signal.addEventListener('abort', () => {
            const abortErr = new Error('Aborted');
            abortErr.name = 'AbortError';
            reject(abortErr);
          });
        });
      }
      if (url === 'http://localhost:8080/api/measurements/by-profile/prof-2') {
        return jsonResponse([
          {
            id: 'm-bob',
            profileId: 'prof-2',
            value: 81.25,
            measuredAt: new Date(2025, 6, 1, 12, 0).toISOString(),
            recordedAt: new Date(2025, 6, 1, 12, 1).toISOString(),
          },
        ]);
      }
      throw new Error(`Unexpected fetch: ${url}`);
    });

    render(<App />);
    const select = await screen.findByLabelText('Select profile');
    await waitFor(() => {
      expect(screen.getByRole('option', { name: 'Bob' })).toBeInTheDocument();
    });

    fireEvent.change(select, { target: { value: 'prof-1' } });
    fireEvent.change(select, { target: { value: 'prof-2' } });

    expect(await screen.findByText('81.25 kg')).toBeInTheDocument();
    expect(firstSignal.aborted).toBe(true);
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });
});
