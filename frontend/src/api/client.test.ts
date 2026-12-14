import { ApiError, fetchJson, setCredentials } from './client';

function respond(status: number, body: string, contentType = 'application/json') {
  return vi.spyOn(globalThis, 'fetch').mockResolvedValue(
    new Response(body, { status, headers: { 'Content-Type': contentType } }),
  );
}

describe('fetchJson', () => {
  it('sends Basic auth and marks the call as XHR', async () => {
    const fetchMock = respond(200, '{"ok":true}');
    setCredentials('admin', 'x');

    await expect(fetchJson('/v1/me')).resolves.toEqual({ ok: true });

    const headers = new Headers(fetchMock.mock.calls[0]?.[1]?.headers);
    expect(headers.get('Authorization')).toBe('Basic YWRtaW46eA==');
    expect(headers.get('X-Requested-With')).toBe('XMLHttpRequest');
  });

  it('turns an API error body into ApiError', async () => {
    respond(409, '{"code":"grace_not_elapsed","message":"Grace window has not passed","timestamp":"2027-01-15T12:00:00Z"}');

    const error = await fetchJson('/v1/periods/1/finalize', { method: 'POST' }).catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 409, code: 'grace_not_elapsed', message: 'Grace window has not passed' });
  });

  it('turns a non-JSON failure into code "unknown"', async () => {
    respond(500, '<html>Bad gateway</html>', 'text/html');

    const error = await fetchJson('/v1/customers').catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 500, code: 'unknown' });
  });

  it('returns undefined for 204 No Content', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(null, { status: 204 }));

    await expect(fetchJson('/v1/periods/1/rerate', { method: 'POST' })).resolves.toBeUndefined();
  });
});
