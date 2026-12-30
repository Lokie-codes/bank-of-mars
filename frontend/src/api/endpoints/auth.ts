import { apiRequest } from '../client';
import type {
  AcceptedMessage,
  AuthTokenResponse,
  CurrentUser,
  LoginRequest,
  RegisterRequest,
} from '../types';

export const authApi = {
  register: (payload: RegisterRequest) =>
    apiRequest<AcceptedMessage>('/auth/register', {
      method: 'POST',
      body: payload,
      auth: false,
    }),

  login: (payload: LoginRequest) =>
    apiRequest<AuthTokenResponse>('/auth/login', {
      method: 'POST',
      body: payload,
      auth: false,
    }),

  logout: () =>
    apiRequest<void>('/auth/logout', {
      method: 'POST',
    }),

  me: () => apiRequest<CurrentUser>('/auth/me'),
};
