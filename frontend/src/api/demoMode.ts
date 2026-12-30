import type {
  Account,
  CurrentUser,
  FundingInstrument,
  LedgerEntry,
  Notification,
  Transfer,
  TransferJourney,
  TransferQuote,
} from './types';
import { BomApiError } from './errors';
import { convertMinorIndicative } from '@/lib/money';

const DEMO_USERS: CurrentUser[] = [
  {
    userId: '2520643b-14f3-413c-b5cb-a7c5a18a0482',
    email: 'aria.vance@gale.mars',
    roles: ['CUSTOMER'],
    residence: 'MARS',
    colonyCode: 'GALE',
    status: 'ACTIVE',
  },
  {
    userId: '2520643b-14f3-413c-b5cb-a7c5a18a0483',
    email: 'kael.thorne@hellas.mars',
    roles: ['CUSTOMER'],
    residence: 'MARS',
    colonyCode: 'HELLAS',
    status: 'ACTIVE',
  },
  {
    userId: '2520643b-14f3-413c-b5cb-a7c5a18a0484',
    email: 'ops@bankofmars.local',
    roles: ['OPS', 'CUSTOMER'],
    residence: 'MARS',
    colonyCode: 'OLYMPUS',
    status: 'ACTIVE',
  },
  {
    userId: '2520643b-14f3-413c-b5cb-a7c5a18a0485',
    email: 'admin@bankofmars.local',
    roles: ['ADMIN', 'OPS', 'AUDITOR', 'CUSTOMER'],
    residence: 'MARS',
    colonyCode: 'GALE',
    status: 'ACTIVE',
  },
  {
    userId: '2520643b-14f3-413c-b5cb-a7c5a18a0486',
    email: 'elena.rossi@london.earth',
    roles: ['CUSTOMER'],
    residence: 'EARTH',
    colonyCode: null,
    status: 'ACTIVE',
  },
];

const DEMO_USER_STORAGE_KEY = 'bom-demo-user-email';

function getActiveDemoUser(): CurrentUser {
  try {
    const saved = sessionStorage.getItem(DEMO_USER_STORAGE_KEY);
    if (saved) {
      const found = DEMO_USERS.find((u) => u.email.toLowerCase() === saved.toLowerCase());
      if (found) return found;
    }
  } catch {
    // Ignore storage access restrictions
  }
  return DEMO_USERS[0]!;
}

function setActiveDemoUser(email: string): void {
  try {
    sessionStorage.setItem(DEMO_USER_STORAGE_KEY, email.toLowerCase());
  } catch {
    // Ignore storage access restrictions
  }
}

function clearActiveDemoUser(): void {
  try {
    sessionStorage.removeItem(DEMO_USER_STORAGE_KEY);
  } catch {
    // Ignore storage access restrictions
  }
}

const nowIso = () => new Date().toISOString();
const calcMsd = (ms = Date.now()) => (ms - Date.UTC(2000, 0, 6, 0, 0, 0)) / 88_775_244.09 + 44_796;
const formatMtc = (msd: number) => {
  const frac = ((msd % 1) + 1) % 1;
  const secs = Math.floor(frac * 86400);
  const h = Math.floor(secs / 3600).toString().padStart(2, '0');
  const m = Math.floor((secs % 3600) / 60).toString().padStart(2, '0');
  const s = (secs % 60).toString().padStart(2, '0');
  return `${h}:${m}:${s}`;
};

let seqCounter = 9185;
type DemoAccount = Account & { ownerEmail: string };
let demoAccounts: DemoAccount[] = [
  {
    id: '11111111-1111-4111-8111-111111111102',
    ownerEmail: 'aria.vance@gale.mars',
    accountNumber: 'UNI-GALE-DEMO-0002',
    type: 'SAVINGS',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'UNI',
    status: 'ACTIVE',
    balanceMinor: 10_000_000,
  },
  {
    id: '11111111-1111-4111-8111-111111111101',
    ownerEmail: 'aria.vance@gale.mars',
    accountNumber: 'UNI-GALE-DEMO-0001',
    type: 'CHECKING',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'UNI',
    status: 'ACTIVE',
    balanceMinor: 2_500_000,
  },
  {
    id: '11111111-1111-4111-8111-111111111103',
    ownerEmail: 'kael.thorne@hellas.mars',
    accountNumber: 'UNI-HELLAS-DEMO-0001',
    type: 'CHECKING',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'UNI',
    status: 'ACTIVE',
    balanceMinor: 1_850_000,
  },
  {
    id: '11111111-1111-4111-8111-111111111104',
    ownerEmail: 'ops@bankofmars.local',
    accountNumber: 'UNI-OLYMPUS-OPS-0001',
    type: 'CHECKING',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'UNI',
    status: 'ACTIVE',
    balanceMinor: 500_000,
  },
  {
    id: '11111111-1111-4111-8111-111111111105',
    ownerEmail: 'admin@bankofmars.local',
    accountNumber: 'UNI-GALE-ADMIN-0001',
    type: 'CHECKING',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'UNI',
    status: 'ACTIVE',
    balanceMinor: 5_000_000,
  },
  {
    id: '11111111-1111-4111-8111-111111111106',
    ownerEmail: 'elena.rossi@london.earth',
    accountNumber: 'UNI-EARTH-DEMO-0001',
    type: 'CHECKING',
    accountClass: 'LIABILITY',
    normalSide: 'CREDIT',
    currency: 'UNI',
    status: 'ACTIVE',
    balanceMinor: 1_200_000,
  },
];

const toPublicAccount = ({ ownerEmail: _ownerEmail, ...acct }: DemoAccount): Account => acct;

type DemoFunding = FundingInstrument & { ownerEmail: string };
let demoFunding: DemoFunding[] = [
  {
    id: '22222222-2222-4222-8222-222222222201',
    ownerEmail: 'aria.vance@gale.mars',
    kind: 'BANK_ACCOUNT',
    maskedDisplay: 'USD-****-4482',
    currency: 'USD',
    status: 'ACTIVE',
  },
  {
    id: '22222222-2222-4222-8222-222222222202',
    ownerEmail: 'elena.rossi@london.earth',
    kind: 'BANK_ACCOUNT',
    maskedDisplay: 'GBP-****-7712',
    currency: 'GBP',
    status: 'ACTIVE',
  },
  {
    id: '22222222-2222-4222-8222-222222222203',
    ownerEmail: 'elena.rossi@london.earth',
    kind: 'BANK_ACCOUNT',
    maskedDisplay: 'USD-****-9024',
    currency: 'USD',
    status: 'ACTIVE',
  },
];
const toPublicFunding = ({ ownerEmail: _ownerEmail, ...fi }: DemoFunding): FundingInstrument => fi;

let demoTransfers: Transfer[] = [
  {
    id: 'c33ec24b-4e92-4f42-b1a1-000000008841',
    direction: 'MARS_TO_EARTH',
    status: 'IN_TRANSIT',
    fromAccountId: '11111111-1111-4111-8111-111111111101',
    toEarthMasked: 'CH93-****-5295-7',
    amountMinor: 450_000,
    feeMinor: 150,
    currency: 'UNI',
    settlementAmountMinor: 450_000,
    settlementCurrency: 'USD',
    fxRate: '1.00000000',
    valueDate: new Date().toISOString().slice(0, 10),
    msdValueDate: Math.floor(calcMsd()),
    cancelWindowUntil: new Date(Date.now() + 25 * 60_000).toISOString(),
    eta: {
      earthUtc: new Date(Date.now() + 14 * 60_000).toISOString(),
      marsMsd: calcMsd() + 0.01,
      marsMtc: formatMtc(calcMsd() + 0.01),
      confidence: 'HIGH',
    },
    createdAt: new Date(Date.now() - 12 * 60_000).toISOString(),
  },
  {
    id: '499033cb-1d7a-4b11-9c22-000000000102',
    direction: 'MARS_TO_MARS',
    status: 'SETTLED',
    fromAccountId: '11111111-1111-4111-8111-111111111102',
    toAccountId: '11111111-1111-4111-8111-111111111101',
    amountMinor: 125_000,
    feeMinor: 50,
    currency: 'UNI',
    settlementAmountMinor: 125_000,
    settlementCurrency: 'UNI',
    fxRate: '1.00000000',
    valueDate: new Date().toISOString().slice(0, 10),
    msdValueDate: Math.floor(calcMsd()),
    createdAt: new Date(Date.now() - 90 * 60_000).toISOString(),
    settledAt: new Date(Date.now() - 90 * 60_000).toISOString(),
  },
];

const demoLedger: Record<string, LedgerEntry[]> = {
  '11111111-1111-4111-8111-111111111102': [
    {
      id: '33333333-3333-4333-8333-333333330001',
      sequence: 9181,
      journalId: '44444444-4444-4444-8444-444444440001',
      sourceType: 'ISSUANCE',
      side: 'CREDIT',
      amountMinor: 10_000_000,
      currency: 'UNI',
      valueDate: new Date().toISOString().slice(0, 10),
      msdValueDate: Math.floor(calcMsd()),
      createdAt: new Date(Date.now() - 24 * 3600_000).toISOString(),
    },
  ],
  '11111111-1111-4111-8111-111111111101': [
    {
      id: '33333333-3333-4333-8333-333333330002',
      sequence: 9182,
      journalId: '44444444-4444-4444-8444-444444440002',
      sourceType: 'ISSUANCE',
      side: 'CREDIT',
      amountMinor: 2_500_000,
      currency: 'UNI',
      valueDate: new Date().toISOString().slice(0, 10),
      msdValueDate: Math.floor(calcMsd()),
      createdAt: new Date(Date.now() - 24 * 3600_000).toISOString(),
    },
  ],
  '11111111-1111-4111-8111-111111111103': [
    {
      id: '33333333-3333-4333-8333-333333330003',
      sequence: 9183,
      journalId: '44444444-4444-4444-8444-444444440003',
      sourceType: 'ISSUANCE',
      side: 'CREDIT',
      amountMinor: 1_850_000,
      currency: 'UNI',
      valueDate: new Date().toISOString().slice(0, 10),
      msdValueDate: Math.floor(calcMsd()),
      createdAt: new Date(Date.now() - 24 * 3600_000).toISOString(),
    },
  ],
  '11111111-1111-4111-8111-111111111104': [
    {
      id: '33333333-3333-4333-8333-333333330004',
      sequence: 9184,
      journalId: '44444444-4444-4444-8444-444444440004',
      sourceType: 'ISSUANCE',
      side: 'CREDIT',
      amountMinor: 500_000,
      currency: 'UNI',
      valueDate: new Date().toISOString().slice(0, 10),
      msdValueDate: Math.floor(calcMsd()),
      createdAt: new Date(Date.now() - 24 * 3600_000).toISOString(),
    },
  ],
  '11111111-1111-4111-8111-111111111105': [
    {
      id: '33333333-3333-4333-8333-333333330005',
      sequence: 9185,
      journalId: '44444444-4444-4444-8444-444444440005',
      sourceType: 'ISSUANCE',
      side: 'CREDIT',
      amountMinor: 5_000_000,
      currency: 'UNI',
      valueDate: new Date().toISOString().slice(0, 10),
      msdValueDate: Math.floor(calcMsd()),
      createdAt: new Date(Date.now() - 24 * 3600_000).toISOString(),
    },
  ],
  '11111111-1111-4111-8111-111111111106': [
    {
      id: '33333333-3333-4333-8333-333333330006',
      sequence: 9186,
      journalId: '44444444-4444-4444-8444-444444440006',
      sourceType: 'ISSUANCE',
      side: 'CREDIT',
      amountMinor: 1_200_000,
      currency: 'UNI',
      valueDate: new Date().toISOString().slice(0, 10),
      msdValueDate: Math.floor(calcMsd()),
      createdAt: new Date(Date.now() - 24 * 3600_000).toISOString(),
    },
  ],
};

let demoNotifications: Notification[] = [
  {
    id: '55555555-5555-4555-8555-555555550001',
    transferId: demoTransfers[0]!.id,
    type: 'TRANSFER_IN_TRANSIT',
    deliveryStatus: 'SENT',
    readAt: null,
    createdAt: new Date(Date.now() - 10 * 60_000).toISOString(),
  },
];

const demoQuotes = new Map<string, TransferQuote>();

function makeUuid(): string {
  return typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `demo-${Date.now()}-${Math.floor(Math.random() * 10000)}`;
}

function buildJourney(tx: Transfer): TransferJourney {
  const msdNow = calcMsd();
  return {
    transferId: tx.id,
    direction: tx.direction,
    status: tx.status,
    queuePosition: tx.status === 'QUEUED_FOR_EARTH' || tx.status === 'IN_TRANSIT' ? 1 : null,
    lightTimeSeconds: 862,
    distanceKm: 258_420_000,
    eta: tx.eta,
    events: [
      {
        state: 'INITIATED',
        observedAtUtc: tx.createdAt,
        observedAtMsd: msdNow - 0.02,
        planet: tx.direction === 'EARTH_TO_MARS' ? 'EARTH' : 'MARS',
        note: 'Transfer accepted and double-entry hold committed.',
      },
      ...(tx.status !== 'INITIATED'
        ? [
            {
              state: tx.status,
              observedAtUtc: nowIso(),
              observedAtMsd: msdNow,
              planet: tx.status === 'EARTH_RECEIVED' ? ('EARTH' as const) : ('MARS' as const),
              note:
                tx.status === 'SETTLED'
                  ? 'Finality confirmed.'
                  : tx.status === 'CANCELLED'
                    ? 'Cancelled prior to batch departure; funds restored.'
                    : 'Transmitted across Phobos Relay B optical link (demo simulation).',
            },
          ]
        : []),
    ],
  };
}

export async function handleDemoRequest<T>(
  path: string,
  method: string,
  body?: unknown,
  query?: Record<string, string | number | boolean | undefined | null>,
): Promise<T> {
  await new Promise((r) => setTimeout(r, 90));
  const cleanPath = path.startsWith('/') ? path : `/${path}`;
  const msd = calcMsd();

  // Public & Telemetry
  if (method === 'GET' && cleanPath === '/time/now') {
    return {
      utc: nowIso(),
      msd,
      mtc: formatMtc(msd),
      colonies: { GALE: formatMtc(msd + 0.38), HELLAS: formatMtc(msd + 0.19), OLYMPUS: formatMtc(msd - 0.37) },
    } as T;
  }
  if (method === 'GET' && cleanPath === '/earth-link/status') {
    return {
      status: 'UP',
      distanceKm: 258_420_000,
      oneWayLightTimeSeconds: 862,
      roundTripSeconds: 1724,
      queueDepth: demoTransfers.filter((t) => t.status === 'QUEUED_FOR_EARTH').length,
      moratoriumEndsAt: null,
      asOfUtc: nowIso(),
    } as T;
  }
  if (method === 'GET' && cleanPath === '/earth-link/conjunction') {
    return {
      windows: [
        { conjunctionAt: '2026-01-09T11:07:00Z', moratoriumStart: '2026-01-02T00:00:00Z', moratoriumEnd: '2026-01-16T23:59:00Z', minSepDeg: 0.6, source: 'JPL_HORIZONS' },
        { conjunctionAt: '2028-03-21T01:56:00Z', moratoriumStart: '2028-03-14T00:00:00Z', moratoriumEnd: '2028-03-28T23:59:00Z', minSepDeg: 0.9, source: 'JPL_HORIZONS' },
        { conjunctionAt: '2030-05-25T12:00:00Z', moratoriumStart: '2030-05-18T00:00:00Z', moratoriumEnd: '2030-06-01T23:59:00Z', minSepDeg: 1.1, source: 'JPL_HORIZONS' },
      ],
    } as T;
  }
  if (method === 'GET' && cleanPath === '/status') {
    return {
      linkStatus: 'UP',
      queueDepth: demoTransfers.filter((t) => t.status === 'QUEUED_FOR_EARTH').length,
      dlqDepth: 0,
      settlementP95Ms: 174,
      sloWindow: '28d_excl_moratorium',
      reconciliation: {
        status: 'CLEAN',
        asOfMarsMsd: Math.floor(msd),
        asOfEarthUtc: nowIso(),
        inFlightM2eMinor: 450_000,
        inFlightE2mMinor: 0,
        unreconciledSuspenseMinor: 0,
        lagSols: 0,
      },
    } as T;
  }
  if (method === 'GET' && cleanPath.startsWith('/track/')) {
    return buildJourney(demoTransfers[0]!) as T;
  }

  // Auth
  if (method === 'POST' && cleanPath === '/auth/login') {
    const email = ((body as { email?: string } | undefined)?.email ?? '').trim().toLowerCase();
    const matched = DEMO_USERS.find((u) => u.email.toLowerCase() === email);
    if (!matched) {
      throw new BomApiError({
        status: 401,
        code: 'UNAUTHORIZED',
        message: 'Unknown demo user. Try aria.vance@gale.mars, kael.thorne@hellas.mars, elena.rossi@london.earth, ops@bankofmars.local, or admin@bankofmars.local.',
      });
    }
    setActiveDemoUser(matched.email);
    return {
      accessToken: 'demo-access-token',
      refreshToken: 'demo-refresh-token-012345678901234567890123',
      tokenType: 'Bearer',
      expiresInSeconds: 3600,
    } as T;
  }
  if (method === 'POST' && cleanPath === '/auth/refresh') {
    return {
      accessToken: 'demo-access-token',
      refreshToken: 'demo-refresh-token-012345678901234567890123',
      tokenType: 'Bearer',
      expiresInSeconds: 3600,
    } as T;
  }
  if (method === 'POST' && cleanPath === '/auth/register') {
    return { message: 'Demo mode: registration request accepted (simulated).' } as T;
  }
  if (method === 'POST' && cleanPath === '/auth/logout') {
    clearActiveDemoUser();
    return undefined as T;
  }
  if (method === 'GET' && cleanPath === '/auth/me') {
    return getActiveDemoUser() as T;
  }

  // Accounts & Funding
  if (method === 'GET' && cleanPath === '/accounts') {
    const active = getActiveDemoUser();
    const items = demoAccounts.filter((a) => a.ownerEmail === active.email).map(toPublicAccount);
    return { items, nextCursor: null, hasMore: false } as T;
  }
  if (method === 'POST' && cleanPath === '/accounts') {
    const active = getActiveDemoUser();
    const req = body as { type: 'CHECKING' | 'SAVINGS' };
    const ownedCount = demoAccounts.filter((a) => a.ownerEmail === active.email).length;
    const created: DemoAccount = {
      id: makeUuid(),
      ownerEmail: active.email,
      accountNumber: `UNI-${active.colonyCode ?? 'EARTH'}-DEMO-000${ownedCount + 1}`,
      type: req.type,
      accountClass: 'LIABILITY',
      normalSide: 'CREDIT',
      currency: 'UNI',
      status: 'ACTIVE',
      balanceMinor: 0,
    };
    demoAccounts = [...demoAccounts, created];
    demoLedger[created.id] = [];
    return toPublicAccount(created) as T;
  }
  if (method === 'GET' && /^\/accounts\/[^/]+\/ledger$/.test(cleanPath)) {
    const id = decodeURIComponent(cleanPath.split('/')[2] ?? '');
    return { items: demoLedger[id] ?? [], nextCursor: null, hasMore: false } as T;
  }
  if (method === 'GET' && cleanPath === '/funding-instruments') {
    const active = getActiveDemoUser();
    return { items: demoFunding.filter((f) => f.ownerEmail === active.email).map(toPublicFunding) } as T;
  }
  if (method === 'POST' && cleanPath === '/funding-instruments') {
    const active = getActiveDemoUser();
    const req = body as { kind: FundingInstrument['kind']; currency: 'USD' | 'GBP'; externalRefToken: string };
    const created: DemoFunding = {
      id: makeUuid(),
      ownerEmail: active.email,
      kind: req.kind,
      maskedDisplay: `${req.currency}-****-${req.externalRefToken.slice(-4)}`,
      currency: req.currency,
      status: 'ACTIVE',
    };
    demoFunding = [...demoFunding, created];
    return toPublicFunding(created) as T;
  }

  // Quotes & Transfers
  if (method === 'POST' && cleanPath === '/transfers/quote') {
    const req = body as { direction: Transfer['direction']; sourceCurrency: 'UNI' | 'USD' | 'GBP'; targetCurrency: 'UNI' | 'USD' | 'GBP'; amountMinor: number };
    const fxRate =
      req.sourceCurrency === 'GBP' && req.targetCurrency !== 'GBP'
        ? '1.27000000'
        : req.sourceCurrency !== 'GBP' && req.targetCurrency === 'GBP'
          ? '0.78740157'
          : '1.00000000';
    const settlementMinor = Number(convertMinorIndicative(BigInt(req.amountMinor), fxRate));
    const quote: TransferQuote = {
      quoteId: makeUuid(),
      direction: req.direction,
      sourceCurrency: req.sourceCurrency,
      targetCurrency: req.targetCurrency,
      amountMinor: req.amountMinor,
      feeMinor: req.direction === 'MARS_TO_MARS' ? 50 : 150,
      fxRate,
      settlementMinor,
      valueDate: new Date().toISOString().slice(0, 10),
      msdValueDate: Math.floor(msd),
      afterCutoff: false,
      conjunctionActive: false,
      lightTimeSeconds: 862,
      expiresAt: new Date(Date.now() + 15 * 60_000).toISOString(),
    };
    demoQuotes.set(quote.quoteId, quote);
    return quote as T;
  }
  if (method === 'GET' && cleanPath === '/transfers') {
    const statusFilter = query?.status ? String(query.status) : '';
    const items = statusFilter ? demoTransfers.filter((t) => t.status === statusFilter) : demoTransfers;
    return { items, nextCursor: null, hasMore: false } as T;
  }
  if (method === 'GET' && /^\/transfers\/[^/]+\/journey$/.test(cleanPath)) {
    const id = decodeURIComponent(cleanPath.split('/')[2] ?? '');
    const tx = demoTransfers.find((t) => t.id === id);
    if (!tx) throw new BomApiError({ status: 404, code: 'NOT_FOUND' });
    return buildJourney(tx) as T;
  }
  if (method === 'POST' && /^\/transfers\/[^/]+\/cancel$/.test(cleanPath)) {
    const id = decodeURIComponent(cleanPath.split('/')[2] ?? '');
    const tx = demoTransfers.find((t) => t.id === id);
    if (!tx) throw new BomApiError({ status: 404, code: 'NOT_FOUND' });
    const updated: Transfer = { ...tx, status: 'CANCELLED', cancelWindowUntil: null };
    demoTransfers = demoTransfers.map((t) => (t.id === id ? updated : t));
    if (tx.fromAccountId) {
      demoAccounts = demoAccounts.map((a) =>
        a.id === tx.fromAccountId ? { ...a, balanceMinor: a.balanceMinor + tx.amountMinor + tx.feeMinor } : a,
      );
    }
    return updated as T;
  }
  if (method === 'POST' && (cleanPath === '/transfers' || cleanPath === '/transfers/earth' || cleanPath === '/transfers/earth-to-mars')) {
    const req = body as { fromAccountId?: string; toAccountId?: string; toEarthAccountToken?: string; quoteId?: string; amountMinor: number; currency: 'UNI' | 'USD' | 'GBP' };
    const isM2M = cleanPath === '/transfers';
    const isE2M = cleanPath === '/transfers/earth-to-mars';
    const quote = req.quoteId ? demoQuotes.get(req.quoteId) : undefined;
    const feeMinor = isM2M ? 50 : 150;
    const totalDebit = req.amountMinor + feeMinor;

    if (!isE2M && req.fromAccountId) {
      const src = demoAccounts.find((a) => a.id === req.fromAccountId);
      if (src && src.balanceMinor < totalDebit) {
        throw new BomApiError({ status: 422, code: 'INSUFFICIENT_FUNDS' });
      }
      demoAccounts = demoAccounts.map((a) =>
        a.id === req.fromAccountId ? { ...a, balanceMinor: a.balanceMinor - totalDebit } : a,
      );
      const entry: LedgerEntry = {
        id: makeUuid(),
        sequence: ++seqCounter,
        journalId: makeUuid(),
        sourceType: isM2M ? 'M2M_TRANSFER' : 'M2E_HOLD',
        side: 'DEBIT',
        amountMinor: totalDebit,
        currency: 'UNI',
        valueDate: new Date().toISOString().slice(0, 10),
        msdValueDate: Math.floor(msd),
        createdAt: nowIso(),
      };
      demoLedger[req.fromAccountId] = [entry, ...(demoLedger[req.fromAccountId] ?? [])];
    }

    if ((isM2M || isE2M) && req.toAccountId) {
      const creditMinor = quote ? quote.settlementMinor : req.amountMinor;
      demoAccounts = demoAccounts.map((a) =>
        a.id === req.toAccountId ? { ...a, balanceMinor: a.balanceMinor + creditMinor } : a,
      );
    }

    const tx: Transfer = {
      id: makeUuid(),
      direction: isM2M ? 'MARS_TO_MARS' : isE2M ? 'EARTH_TO_MARS' : 'MARS_TO_EARTH',
      status: isM2M ? 'SETTLED' : 'QUEUED_FOR_EARTH',
      fromAccountId: req.fromAccountId,
      toAccountId: req.toAccountId,
      toEarthMasked: req.toEarthAccountToken ? `${req.toEarthAccountToken.slice(0, 4)}-****-${req.toEarthAccountToken.slice(-4)}` : undefined,
      amountMinor: req.amountMinor,
      feeMinor,
      currency: req.currency,
      settlementAmountMinor: quote?.settlementMinor ?? req.amountMinor,
      settlementCurrency: quote?.targetCurrency ?? 'UNI',
      fxRate: quote?.fxRate ?? '1.00000000',
      valueDate: new Date().toISOString().slice(0, 10),
      msdValueDate: Math.floor(msd),
      cancelWindowUntil: isM2M ? null : new Date(Date.now() + 25 * 60_000).toISOString(),
      eta: isM2M
        ? undefined
        : {
            earthUtc: new Date(Date.now() + 28 * 60_000).toISOString(),
            marsMsd: msd + 0.02,
            marsMtc: formatMtc(msd + 0.02),
            confidence: 'HIGH',
          },
      createdAt: nowIso(),
      settledAt: isM2M ? nowIso() : null,
    };
    demoTransfers = [tx, ...demoTransfers];
    demoNotifications = [
      { id: makeUuid(), transferId: tx.id, type: isM2M ? 'TRANSFER_SETTLED' : 'TRANSFER_QUEUED', deliveryStatus: 'SENT', readAt: null, createdAt: nowIso() },
      ...demoNotifications,
    ];
    return tx as T;
  }

  // Notifications
  if (method === 'GET' && cleanPath === '/notifications') {
    return { items: demoNotifications, nextCursor: null, hasMore: false } as T;
  }
  if (method === 'POST' && /^\/notifications\/[^/]+\/read$/.test(cleanPath)) {
    const id = decodeURIComponent(cleanPath.split('/')[2] ?? '');
    demoNotifications = demoNotifications.map((n) => (n.id === id ? { ...n, readAt: nowIso() } : n));
    return undefined as T;
  }

  throw new BomApiError({ status: 404, code: 'NOT_FOUND' });
}
