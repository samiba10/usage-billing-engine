import { useEffect, useState } from 'react';
import { fetchJson } from './client';

export interface ApiState<T> {
  data: T | undefined;
  error: unknown;
  loading: boolean;
}

/** GETs `path` (null = nothing to load yet). A newer path replaces an older answer that arrives late. */
export function useApi<T>(path: string | null): ApiState<T> {
  const [state, setState] = useState<ApiState<T>>({ data: undefined, error: null, loading: path !== null });

  useEffect(() => {
    if (path === null) {
      setState({ data: undefined, error: null, loading: false });
      return;
    }
    let current = true;
    setState({ data: undefined, error: null, loading: true });
    fetchJson<T>(path).then(
      (data) => current && setState({ data, error: null, loading: false }),
      (error: unknown) => current && setState({ data: undefined, error, loading: false }),
    );
    return () => {
      current = false;
    };
  }, [path]);

  return state;
}
