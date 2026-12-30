import { apiRequest } from '../client';
import type {
  ConjunctionWindowList,
  DualPlanetTime,
  EarthLinkStatus,
  NotificationPage,
  PublicStatus,
  TransferJourney,
} from '../types';

export const telemetryApi = {
  getTimeNow: () => apiRequest<DualPlanetTime>('/time/now', { auth: false }),
  getEarthLinkStatus: () => apiRequest<EarthLinkStatus>('/earth-link/status', { auth: false }),
  getConjunctions: () => apiRequest<ConjunctionWindowList>('/earth-link/conjunction', { auth: false }),
  getPublicStatus: () => apiRequest<PublicStatus>('/status', { auth: false }),
  trackShared: (shareToken: string) =>
    apiRequest<TransferJourney>(`/track/${encodeURIComponent(shareToken)}`, { auth: false }),
};

export const notificationsApi = {
  list: (params?: { cursor?: string; limit?: number }) =>
    apiRequest<NotificationPage>('/notifications', {
      query: { cursor: params?.cursor, limit: params?.limit ?? 20 },
    }),

  markRead: (id: string) =>
    apiRequest<void>(`/notifications/${encodeURIComponent(id)}/read`, {
      method: 'POST',
    }),
};
