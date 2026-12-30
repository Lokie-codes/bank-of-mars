export interface BondTranche {
  id: string;
  issuer: string;
  series: string;
  description: string;
  apyBasisPoints: number;
  maturitySol: string;
  minPrincipalMinor: bigint;
}

export interface BondHolding {
  id: string;
  issuance: string;
  couponBasisPoints: number;
  maturitySol: string;
  principalMinor: bigint;
}

export interface BondsSnapshot {
  nextCouponSol: string;
  openTranches: BondTranche[];
  holdings: BondHolding[];
}

const STORAGE_KEY = 'bom-p2-bonds-preview';

export const INITIAL_BONDS_SNAPSHOT: BondsSnapshot = {
  nextCouponSol: 'MSD 60842',
  openTranches: [
    {
      id: 'olympus-s4',
      issuer: 'Olympus Mons Municipal Bond',
      series: 'Series IV · Atmospheric Dome Expansion',
      description: 'Backed by Meridianis municipal oxygen & thermal utility revenues. Quarterly MRS coupon.',
      apyBasisPoints: 640,
      maturitySol: 'MSD 62140',
      minPrincipalMinor: 100_000n, // 1,000.00 MRS
    },
    {
      id: 'valles-s2',
      issuer: 'Valles Marineris Rail Authority',
      series: 'Series II · Maglev Freight Corridor',
      description: 'Senior secured infrastructure notes for canyon ore & water-ice freight lines.',
      apyBasisPoints: 585,
      maturitySol: 'MSD 61920',
      minPrincipalMinor: 250_000n, // 2,500.00 MRS
    },
  ],
  holdings: [
    {
      id: 'hold-olympus-s3',
      issuance: 'Olympus Mons Municipal · Series III',
      couponBasisPoints: 640,
      maturitySol: 'MSD 61510',
      principalMinor: 4_000_000n, // 40,000.00 MRS
    },
    {
      id: 'hold-jezero-water',
      issuance: 'Jezero Water Reclamation Trust',
      couponBasisPoints: 582,
      maturitySol: 'MSD 61180',
      principalMinor: 2_450_000n, // 24,500.00 MRS
    },
  ],
};

function serialize(snapshot: BondsSnapshot): string {
  return JSON.stringify(snapshot, (_k, v) => (typeof v === 'bigint' ? v.toString() : v));
}

function deserialize(raw: string): BondsSnapshot | null {
  try {
    const parsed = JSON.parse(raw) as {
      nextCouponSol: string;
      openTranches: Array<Omit<BondTranche, 'minPrincipalMinor'> & { minPrincipalMinor: string }>;
      holdings: Array<Omit<BondHolding, 'principalMinor'> & { principalMinor: string }>;
    };
    return {
      nextCouponSol: parsed.nextCouponSol,
      openTranches: parsed.openTranches.map((t) => ({
        ...t,
        minPrincipalMinor: BigInt(t.minPrincipalMinor),
      })),
      holdings: parsed.holdings.map((h) => ({
        ...h,
        principalMinor: BigInt(h.principalMinor),
      })),
    };
  } catch {
    return null;
  }
}

export const bondsService = {
  load(): BondsSnapshot {
    try {
      const saved = sessionStorage.getItem(STORAGE_KEY);
      if (saved) {
        const parsed = deserialize(saved);
        if (parsed) return parsed;
      }
    } catch {
      // Ignore storage access errors
    }
    return INITIAL_BONDS_SNAPSHOT;
  },

  subscribe(snapshot: BondsSnapshot, tranche: BondTranche, amountMinor: bigint): BondsSnapshot {
    const next: BondsSnapshot = {
      ...snapshot,
      holdings: [
        {
          id: `${tranche.id}-${Date.now()}`,
          issuance: `${tranche.issuer} · ${tranche.series.split(' · ')[0] ?? tranche.series}`,
          couponBasisPoints: tranche.apyBasisPoints,
          maturitySol: tranche.maturitySol,
          principalMinor: amountMinor,
        },
        ...snapshot.holdings,
      ],
    };
    try {
      sessionStorage.setItem(STORAGE_KEY, serialize(next));
    } catch {
      // Ignore storage errors
    }
    return next;
  },

  reset(): BondsSnapshot {
    try {
      sessionStorage.removeItem(STORAGE_KEY);
    } catch {
      // Ignore
    }
    return INITIAL_BONDS_SNAPSHOT;
  },
};

export function formatBasisPoints(bps: number): string {
  const whole = Math.floor(bps / 100);
  const frac = (bps % 100).toString().padStart(2, '0');
  return `${whole}.${frac}%`;
}

export function computeWeightedApyBps(holdings: ReadonlyArray<BondHolding>): number {
  const totalPrincipal = holdings.reduce((acc, h) => acc + h.principalMinor, 0n);
  if (totalPrincipal === 0n) return 0;
  const weightedSum = holdings.reduce(
    (acc, h) => acc + h.principalMinor * BigInt(h.couponBasisPoints),
    0n,
  );
  return Number(weightedSum / totalPrincipal);
}
