const EARTH_TO_MARS_SOL_RATIO = 86400 / 88775.24409;

export interface ClockAnchor {
  serverUtcMs: number;
  serverMsd: number;
  clientReceivedMs: number;
}

export function createClockAnchor(serverUtc: string, serverMsd: number, nowMs = Date.now()): ClockAnchor {
  return {
    serverUtcMs: Date.parse(serverUtc),
    serverMsd,
    clientReceivedMs: nowMs,
  };
}

/**
 * Compute drift-corrected Mars Sol Date & MTC string from the latest server anchor.
 */
export function computeLiveMarsTime(anchor: ClockAnchor, nowMs = Date.now()): {
  utcIso: string;
  msd: number;
  mtc: string;
  solDisplay: string;
} {
  const elapsedMs = Math.max(0, nowMs - anchor.clientReceivedMs);
  const utcMs = anchor.serverUtcMs + elapsedMs;
  const elapsedSols = (elapsedMs / 1000) * (EARTH_TO_MARS_SOL_RATIO / 86400);
  const msd = anchor.serverMsd + elapsedSols;
  const solFraction = ((msd % 1) + 1) % 1;
  const totalSeconds = Math.floor(solFraction * 86400);
  const hours = Math.floor(totalSeconds / 3600)
    .toString()
    .padStart(2, '0');
  const minutes = Math.floor((totalSeconds % 3600) / 60)
    .toString()
    .padStart(2, '0');
  const seconds = (totalSeconds % 60).toString().padStart(2, '0');

  return {
    utcIso: new Date(utcMs).toISOString(),
    msd,
    mtc: `${hours}:${minutes}:${seconds}`,
    solDisplay: `MSD ${Math.floor(msd).toLocaleString('en-US')}`,
  };
}

/**
 * Format duration in seconds as compact uppercase telemetry (e.g. 862 -> "14M 22S").
 */
export function formatDurationCompact(totalSeconds: number): string {
  const clamped = Math.max(0, Math.floor(totalSeconds));
  const hours = Math.floor(clamped / 3600);
  const minutes = Math.floor((clamped % 3600) / 60);
  const seconds = clamped % 60;
  if (hours > 0) {
    return `${hours}H ${minutes.toString().padStart(2, '0')}M`;
  }
  return `${minutes.toString().padStart(2, '0')}M ${seconds.toString().padStart(2, '0')}S`;
}

/**
 * Format a UTC ISO timestamp concisely for ledger/table cells (e.g. "14:32 UTC").
 */
export function formatUtcShort(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return date.toISOString().slice(11, 16) + ' UTC';
}

/**
 * Format a UTC ISO timestamp as date + time (e.g. "2026-12-30 · 14:32 UTC").
 */
export function formatUtcDateTime(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return `${date.toISOString().slice(0, 10)} · ${date.toISOString().slice(11, 16)} UTC`;
}

/**
 * Format integer MSD value + UTC time as compact Martian ledger timestamp.
 */
export function formatMsdTimestamp(msdValueDate: number | string, createdAtIso: string): string {
  return `MSD ${msdValueDate} · ${formatUtcShort(createdAtIso).replace(' UTC', '')}`;
}
