import { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { telemetryApi } from '@/api/endpoints/telemetry';
import { computeLiveMarsTime, createClockAnchor } from '@/lib/marsTime';

export function useEarthLinkStatus() {
  return useQuery({
    queryKey: ['earth-link', 'status'],
    queryFn: () => telemetryApi.getEarthLinkStatus(),
    refetchInterval: 15_000,
    staleTime: 10_000,
    retry: 1,
  });
}

export function useConjunctionWindows() {
  return useQuery({
    queryKey: ['earth-link', 'conjunction'],
    queryFn: () => telemetryApi.getConjunctions(),
    refetchInterval: 10 * 60_000,
    staleTime: 5 * 60_000,
    retry: 1,
  });
}

export function usePublicStatus() {
  return useQuery({
    queryKey: ['public-status'],
    queryFn: () => telemetryApi.getPublicStatus(),
    refetchInterval: 20_000,
    staleTime: 10_000,
    retry: 1,
  });
}

export function useDualPlanetTime() {
  const query = useQuery({
    queryKey: ['time', 'now'],
    queryFn: () => telemetryApi.getTimeNow(),
    refetchInterval: 60_000,
    staleTime: 30_000,
    retry: 1,
  });

  const anchor = useMemo(() => {
    if (!query.data) return null;
    return createClockAnchor(query.data.utc, query.data.msd);
  }, [query.data]);

  const [nowMs, setNowMs] = useState(() => Date.now());

  useEffect(() => {
    if (!anchor) return;
    const id = window.setInterval(() => setNowMs(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, [anchor]);

  const live = useMemo(() => {
    if (!anchor) return null;
    return computeLiveMarsTime(anchor, nowMs);
  }, [anchor, nowMs]);

  return {
    ...query,
    live,
    colonies: query.data?.colonies ?? {},
  };
}
