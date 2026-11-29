/**
 * Lemon Desktop API Client.
 * Communicates locally with Lemon backend on 127.0.0.6:10000 or via proxy.
 */

const API_BASE = '/api/v1';

async function request<T>(endpoint: string, options?: RequestInit): Promise<T> {
  const res = await fetch(`${API_BASE}${endpoint}`, {
    ...options,
    headers: {
      'Content-Type': 'application/json',
      ...(options?.headers || {}),
    },
  });

  if (!res.ok) {
    const errorBody = await res.json().catch(() => ({ detail: res.statusText }));
    throw new Error(errorBody.message || errorBody.detail || `Request failed (${res.status})`);
  }

  return res.json();
}

export function getLiveWebSocketUrl(): string {
  const wsProto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  return `${wsProto}//${window.location.host}/api/v1/ws/live`;
}

export const api = {
  // System
  getHealth: () => request<any>('/system/health'),
  getStatus: () => request<any>('/system/status'),

  // DNS
  getDnsStatus: () => request<any>('/dns/status'),
  enableDns: () => request<any>('/dns/enable', { method: 'POST' }),
  disableDns: () => request<any>('/dns/disable', { method: 'POST' }),
  getFocusTimerStatus: () => request<any>('/dns/focus-timer'),
  startFocusTimer: (hours: number, minutes: number) =>
    request<any>('/dns/focus-timer', { method: 'POST', body: JSON.stringify({ hours, minutes }) }),
  getUpstreams: () => request<any>('/dns/upstreams'),
  updateUpstreams: (config: {
    shield_upstream_id?: string;
    shield_upstream_custom?: string;
    always_on_enabled?: boolean;
    always_on_upstream_id?: string;
    always_on_upstream_custom?: string;
  }) => request<any>('/dns/upstreams', { method: 'PUT', body: JSON.stringify(config) }),
  getBlackoutStatus: () => request<any>('/dns/blackout'),
  getDomainRules: () => request<any[]>('/dns/rules'),
  addDomainRule: (domain: string, rule_type: 'ALLOW' | 'BLOCK', passcode: string) =>
    request<any>('/dns/rules', { method: 'POST', body: JSON.stringify({ domain, rule_type, passcode }) }),
  deleteDomainRule: (ruleId: number) =>
    request<any>(`/dns/rules/${ruleId}`, { method: 'DELETE' }),
  getDomainChangeRequests: () =>
    request<any[]>('/dns/requests'),
  cancelDomainChangeRequest: (requestId: number) =>
    request<any>(`/dns/requests/${requestId}/cancel`, { method: 'POST' }),
  getDnsQueries: (limit = 50) => request<any[]>(`/dns/queries?limit=${limit}`),

  // Activity (Local timezone aware by default)
  getToday: (tz?: string) => {
    const timezone = tz || Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
    return request<any>(`/activity/today?timezone=${encodeURIComponent(timezone)}`);
  },
  getYesterday: (tz?: string) => {
    const timezone = tz || Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
    return request<any>(`/activity/yesterday?timezone=${encodeURIComponent(timezone)}`);
  },
  getWeek: (tz?: string) => {
    const timezone = tz || Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
    return request<any>(`/activity/week?timezone=${encodeURIComponent(timezone)}`);
  },
  getMonth: (tz?: string) => {
    const timezone = tz || Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
    return request<any>(`/activity/month?timezone=${encodeURIComponent(timezone)}`);
  },
  getDate: (dateStr: string, tz?: string) => {
    const timezone = tz || Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
    return request<any>(`/activity/date/${dateStr}?timezone=${encodeURIComponent(timezone)}`);
  },
  getRange: (startDate: string, endDate: string, tz?: string) => {
    const timezone = tz || Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
    return request<any>(`/activity/range?start_date=${startDate}&end_date=${endDate}&timezone=${encodeURIComponent(timezone)}`);
  },
  getSessions: (limit = 50, offset = 0, order = 'desc') =>
    request<any>(`/activity/sessions?limit=${limit}&offset=${offset}&order=${order}`),
  getApplications: () => request<any>('/activity/applications'),
  getBrowserActivity: (tz?: string) => {
    const timezone = tz || Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
    return request<any>(`/activity/browser?timezone=${encodeURIComponent(timezone)}`);
  },
  getWebsites: () => request<any>('/activity/websites'),
  getYouTube: () => request<any>('/activity/youtube'),
  getVirtualDesktops: () => request<any>('/activity/virtual-desktops'),

  // Quarantine
  getQuarantines: () => request<any[]>('/quarantine/status'),
  createQuarantine: (target_type: 'DOMAIN' | 'APP', target_value: string, duration_minutes: number, reason?: string) =>
    request<any>('/quarantine', {
      method: 'POST',
      body: JSON.stringify({ target_type, target_value, duration_minutes, reason }),
    }),
  getPendingRequests: () => request<any[]>('/quarantine/pending-requests'),
  cancelPendingRequest: (requestId: number) =>
    request<any>(`/quarantine/cancel-request/${requestId}`, { method: 'POST' }),

  // Strict Mode
  getStrictModeStatus: () => request<any>('/quarantine/strict-mode'),
  enableStrictMode: (passcode: string) =>
    request<any>('/quarantine/strict-mode/enable', {
      method: 'POST',
      body: JSON.stringify({ passcode }),
    }),
  verifyStrictModePasscode: (passcode: string) =>
    request<any>('/quarantine/strict-mode/verify', {
      method: 'POST',
      body: JSON.stringify({ passcode }),
    }),
  startEmergencyCountdown: (passcode: string) =>
    request<any>('/quarantine/strict-mode/emergency-countdown', {
      method: 'POST',
      body: JSON.stringify({ passcode }),
    }),
  completeEmergencyUnlock: () =>
    request<any>('/quarantine/strict-mode/emergency-unlock', { method: 'POST' }),
  cancelEmergencyCountdown: () =>
    request<any>('/quarantine/strict-mode/emergency-cancel', { method: 'POST' }),
  disableStrictMode: (passcode: string) =>
    request<any>('/quarantine/strict-mode/disable', {
      method: 'POST',
      body: JSON.stringify({ passcode }),
    }),

  // Settings
  getSettings: () => request<any>('/settings'),
  updateSettings: (settings: any) =>
    request<any>('/settings', { method: 'PUT', body: JSON.stringify(settings) }),
  checkIntegrity: () => request<any>('/settings/integrity-check', { method: 'POST' }),
  cleanupOldData: () => request<any>('/settings/cleanup', { method: 'POST' }),
};
