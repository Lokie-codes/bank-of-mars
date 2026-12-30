import type { BadgeTone } from '@/components/ui/Badge';
import type { TransferDirection, TransferStatus } from '@/api/types';

export const TERMINAL_TRANSFER_STATUSES: ReadonlySet<TransferStatus> = new Set([
  'SETTLED',
  'CANCELLED',
  'FAILED',
  'REVERSED',
]);

export function isTerminalStatus(status: TransferStatus): boolean {
  return TERMINAL_TRANSFER_STATUSES.has(status);
}

export function getTransferStatusTone(status: TransferStatus): BadgeTone {
  switch (status) {
    case 'SETTLED':
      return 'success';
    case 'IN_TRANSIT':
    case 'QUEUED_FOR_EARTH':
    case 'RETRYING':
    case 'EARTH_RECEIVED':
    case 'INITIATED':
      return 'warning';
    case 'DEAD_LETTER':
    case 'FAILED':
      return 'error';
    case 'CANCELLED':
    case 'REVERSED':
      return 'neutral';
  }
}

export function getTransferStatusLabel(status: TransferStatus): string {
  switch (status) {
    case 'QUEUED_FOR_EARTH':
      return 'QUEUED';
    case 'EARTH_RECEIVED':
      return 'EARTH ACK';
    default:
      return status.replaceAll('_', ' ');
  }
}

export function getDirectionLabel(direction: TransferDirection): string {
  switch (direction) {
    case 'MARS_TO_MARS':
      return 'M2M Instant';
    case 'MARS_TO_EARTH':
      return 'Mars → Earth';
    case 'EARTH_TO_MARS':
      return 'Earth → Mars';
  }
}

export function canCancelTransfer(status: TransferStatus, cancelWindowUntil?: string | null): boolean {
  if (status !== 'QUEUED_FOR_EARTH' && status !== 'INITIATED') return false;
  if (!cancelWindowUntil) return false;
  return Date.parse(cancelWindowUntil) > Date.now();
}
