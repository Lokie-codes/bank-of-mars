export interface CardChannelControls {
  orbitalTransit: boolean;
  earthEcommerce: boolean;
  bioDomeCommissary: boolean;
  regolithCash: boolean;
}

export interface CardAuthorization {
  id: string;
  solTime: string;
  merchant: string;
  channel: string;
  amountMinor: bigint;
}

export interface CardsSnapshot {
  cardName: string;
  frozen: boolean;
  lastFour: string;
  demoFullPan: string;
  demoCvv: string;
  expiry: string;
  cardholderName: string;
  cycleClosesSol: string;
  usedCreditMinor: bigint;
  limitCreditMinor: bigint;
  channels: CardChannelControls;
  authorizations: CardAuthorization[];
}

const STORAGE_KEY = 'bom-p2-cards-preview';

export const INITIAL_CARDS_SNAPSHOT: CardsSnapshot = {
  cardName: 'Titanium Reserve',
  frozen: false,
  lastFour: '4829',
  demoFullPan: '4999 0000 0000 4829',
  demoCvv: '042',
  expiry: '08/2089',
  cardholderName: 'MARS RESIDENT',
  cycleClosesSol: 'MSD 60820',
  usedCreditMinor: 418_050n, // 4,180.50 UNI
  limitCreditMinor: 2_500_000n, // 25,000.00 UNI
  channels: {
    orbitalTransit: true,
    earthEcommerce: true,
    bioDomeCommissary: true,
    regolithCash: false,
  },
  authorizations: [
    {
      id: 'auth-1',
      solTime: 'MSD 60818 · 11:20',
      merchant: 'Meridianis EVA Suit Maintenance',
      channel: 'NFC TERMINAL',
      amountMinor: 34_000n,
    },
    {
      id: 'auth-2',
      solTime: 'MSD 60817 · 19:05',
      merchant: 'Dome 4 Commissary & Supply',
      channel: 'BIOMETRIC POS',
      amountMinor: 11_840n,
    },
  ],
};

function save(snapshot: CardsSnapshot) {
  try {
    sessionStorage.setItem(
      STORAGE_KEY,
      JSON.stringify(snapshot, (_k, v) => (typeof v === 'bigint' ? v.toString() : v)),
    );
  } catch {
    // Ignore storage errors
  }
}

export const cardsService = {
  load(): CardsSnapshot {
    try {
      const raw = sessionStorage.getItem(STORAGE_KEY);
      if (raw) {
        const parsed = JSON.parse(raw) as Omit<CardsSnapshot, 'usedCreditMinor' | 'limitCreditMinor' | 'authorizations'> & {
          usedCreditMinor: string;
          limitCreditMinor: string;
          authorizations: Array<Omit<CardAuthorization, 'amountMinor'> & { amountMinor: string }>;
        };
        return {
          ...parsed,
          usedCreditMinor: BigInt(parsed.usedCreditMinor),
          limitCreditMinor: BigInt(parsed.limitCreditMinor),
          authorizations: parsed.authorizations.map((a) => ({
            ...a,
            amountMinor: BigInt(a.amountMinor),
          })),
        };
      }
    } catch {
      // Ignore parse errors
    }
    return INITIAL_CARDS_SNAPSHOT;
  },

  update(next: CardsSnapshot): CardsSnapshot {
    save(next);
    return next;
  },

  reset(): CardsSnapshot {
    try {
      sessionStorage.removeItem(STORAGE_KEY);
    } catch {
      // Ignore
    }
    return INITIAL_CARDS_SNAPSHOT;
  },
};
