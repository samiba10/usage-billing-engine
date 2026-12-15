import { useCallback, useEffect, useState } from 'react';
import { fetchJson } from './client';

export interface ApiState<T> {
  data: T | undefined;
  error: unknown;
  loading: boolean;
  /** Loads the same path again (after a change the page made). */
  reload: () => void;
}

/** GETs `path` (null = nothing to load yet). A newer path replaces an older answer that arrives late. */
export function useApi<T>(path: string | null): ApiState<T> {
  const [state, setState] = useState<Omit<ApiState<T>, 'reload'>>({
    data: undefined,
    error: null,
    loading: path !== null,
  });
  const [version, setVersion] = useState(0);
  const reload = useCallback(() => setVersion((v) => v + 1), []);

  useEffect(() => {
    if (path === null) {
      setState({ data: undefined, error: null, loading: false });
      return;
    }
    let current = true;
    setState((s) => ({ ...s, error: null, loading: true }));
    fetchJson<T>(path).then(
      (data) => current && setState({ data, error: null, loading: false }),
      (error: unknown) => current && setState({ data: undefined, error, loading: false }),
    );
    return () => {
      current = false;
    };
  }, [path, version]);

  return { ...state, reload };
}
