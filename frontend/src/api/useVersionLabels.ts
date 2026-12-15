import { useEffect, useState } from 'react';
import { fetchJson } from './client';
import type { PlanSummary, PlanVersion } from './types';

/** Plan version id -> `pro v2`, from the catalog. Until it loads (or if it fails), ids show as `version 31`. */
export function useVersionLabels(): (versionId: number) => string {
  const [labels, setLabels] = useState<Map<number, string>>(new Map());

  useEffect(() => {
    let current = true;
    (async () => {
      const plans = await fetchJson<PlanSummary[]>('/v1/plans');
      const all = await Promise.all(
        plans.map((p) => fetchJson<PlanVersion[]>(`/v1/plans/${encodeURIComponent(p.code)}/versions`)),
      );
      const map = new Map<number, string>();
      for (const v of all.flat()) map.set(v.id, `${v.planCode} v${v.version}`);
      if (current) setLabels(map);
    })().catch(() => undefined);
    return () => {
      current = false;
    };
  }, []);

  return (id) => labels.get(id) ?? `version ${id}`;
}
