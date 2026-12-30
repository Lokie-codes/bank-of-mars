import { useEffect, useState } from 'react';
import { Copy, Check } from 'lucide-react';
import { Card } from '@/components/ui/Card';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { AlertBanner } from '@/components/ui/AlertBanner';
import { Modal } from '@/components/ui/Modal';
import { Table, TableBody, TableContainer, TableHead, Td, Th, Tr } from '@/components/ui/Table';
import { useToast } from '@/components/ui/Toast';
import { formatMinor } from '@/lib/money';
import { cardsService, type CardChannelControls } from './cardsService';

const CHANNEL_LABELS: ReadonlyArray<{ key: keyof CardChannelControls; label: string }> = [
  { key: 'orbitalTransit', label: 'Orbital Transit & Airlock' },
  { key: 'earthEcommerce', label: 'Earth-Link E-Commerce' },
  { key: 'bioDomeCommissary', label: 'Bio-Dome Commissary' },
  { key: 'regolithCash', label: 'Regolith Cash Withdrawals' },
];

export function CardsPage() {
  const toast = useToast();
  const [snapshot, setSnapshot] = useState(() => cardsService.load());
  const [revealSeconds, setRevealSeconds] = useState(0);
  const [freezeConfirmOpen, setFreezeConfirmOpen] = useState(false);
  const [copied, setCopied] = useState(false);

  const revealed = revealSeconds > 0;

  useEffect(() => {
    if (revealSeconds <= 0) return;
    const id = window.setInterval(() => setRevealSeconds((s) => Math.max(0, s - 1)), 1000);
    return () => window.clearInterval(id);
  }, [revealSeconds]);

  const utilizationPct = Number((snapshot.usedCreditMinor * 100n) / snapshot.limitCreditMinor);

  function toggleChannel(key: keyof CardChannelControls) {
    if (snapshot.frozen) return;
    const next = cardsService.update({
      ...snapshot,
      channels: {
        ...snapshot.channels,
        [key]: !snapshot.channels[key],
      },
    });
    setSnapshot(next);
  }

  function handleFreezeToggle() {
    const nextFrozen = !snapshot.frozen;
    const next = cardsService.update({
      ...snapshot,
      frozen: nextFrozen,
    });
    setSnapshot(next);
    setFreezeConfirmOpen(false);
    setRevealSeconds(0);
    toast.push({
      tone: nextFrozen ? 'warning' : 'success',
      title: nextFrozen ? 'Titanium Reserve card frozen' : 'Titanium Reserve card reactivated',
    });
  }

  async function copyPan() {
    try {
      await navigator.clipboard.writeText(snapshot.demoFullPan);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      // Ignore clipboard failure
    }
  }

  return (
    <div className="flex flex-col gap-8">
      <AlertBanner
        tone="info"
        title="Simulated Preview · Deferred to Phase 2 (ADR-012)"
        action={
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              setSnapshot(cardsService.reset());
              setRevealSeconds(0);
            }}
          >
            Reset Preview
          </Button>
        }
      >
        Cards, offline NFC purses, and PIN vaults are intentionally excluded from v1 backend scope. This screen demonstrates Phase 2 controls with non-real test fixtures.
      </AlertBanner>

      <section className="grid grid-cols-1 items-start gap-8 lg:grid-cols-12">
        {/* Physical Card Visual (5 cols) */}
        <div className="flex flex-col gap-4 lg:col-span-5">
          <Card
            tone="highest"
            className={`flex flex-col justify-between gap-10 ${snapshot.frozen ? 'opacity-70 border-error' : ''}`}
          >
            <div className="flex items-center justify-between">
              <span className="font-headline text-title-md text-on-surface">
                {snapshot.cardName}
              </span>
              <Badge tone={snapshot.frozen ? 'error' : 'primary'}>
                {snapshot.frozen ? 'FROZEN' : 'ACTIVE'}
              </Badge>
            </div>

            <div className="flex items-center justify-between">
              <svg width="40" height="28" viewBox="0 0 40 28" fill="none" aria-hidden="true" className="text-primary dark:text-primary-container">
                <rect x="1" y="1" width="38" height="26" rx="2" stroke="currentColor" strokeWidth="1.5" />
                <path d="M14 1V27M26 1V27M1 14H39" stroke="currentColor" strokeWidth="1" />
              </svg>
              <span className="font-mono text-mono-sm text-on-surface-variant">
                NFC · BIOMETRIC
              </span>
            </div>

            <div className="flex flex-col gap-3">
              <div className="flex items-center justify-between gap-2">
                <span className="font-mono text-[22px] sm:text-mono-lg tabular-nums text-on-surface whitespace-nowrap">
                  {revealed ? snapshot.demoFullPan : `•••• •••• •••• ${snapshot.lastFour}`}
                </span>
                {revealed ? (
                  <button
                    type="button"
                    onClick={copyPan}
                    aria-label="Copy demo card number"
                    className="rounded-sm border border-outline-variant bg-surface-container p-1.5 text-on-surface-variant hover:text-on-surface cursor-pointer bom-focus"
                  >
                    {copied ? <Check className="h-3.5 w-3.5 text-success-text" /> : <Copy className="h-3.5 w-3.5" />}
                  </button>
                ) : null}
              </div>

              <div className="flex items-center justify-between font-mono text-mono-sm">
                <span className="text-on-surface">{snapshot.cardholderName}</span>
                <span className="tabular-nums text-on-surface-variant">
                  EXP {snapshot.expiry}
                  {revealed ? ` · CVV ${snapshot.demoCvv}` : ''}
                </span>
              </div>
            </div>
          </Card>

          <div className="grid grid-cols-2 gap-3">
            <Button
              variant="secondary"
              disabled={snapshot.frozen}
              onClick={() => setRevealSeconds((s) => (s > 0 ? 0 : 15))}
            >
              {revealed ? `Hide (${revealSeconds}s)` : 'Reveal Credentials'}
            </Button>
            <Button
              variant={snapshot.frozen ? 'primary' : 'destructive'}
              onClick={() => setFreezeConfirmOpen(true)}
            >
              {snapshot.frozen ? 'Unfreeze Card' : 'Freeze Card'}
            </Button>
          </div>
        </div>

        {/* Credit Line & Channel Controls (7 cols) */}
        <Card className="flex flex-col gap-6 lg:col-span-7">
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <h1 className="font-headline text-headline-md text-on-surface">
                Revolving Credit Line
              </h1>
              <p className="font-body text-body-md text-on-surface-variant">
                Cycle closes {snapshot.cycleClosesSol} · Auto-settled from Primary UNI.
              </p>
            </div>
            <span className="font-mono text-mono-md tabular-nums text-on-surface whitespace-nowrap">
              {formatMinor(snapshot.usedCreditMinor, 'UNI', { showCode: false })} /{' '}
              {formatMinor(snapshot.limitCreditMinor, 'UNI')}
            </span>
          </div>

          <div
            role="progressbar"
            aria-valuenow={utilizationPct}
            aria-valuemin={0}
            aria-valuemax={100}
            aria-label="Credit line utilization"
            className="h-2 w-full overflow-hidden rounded-sm bg-surface-container-high"
          >
            <div
              className="h-full bg-primary dark:bg-primary-container transition-all duration-surface-enter"
              style={{ width: `${Math.min(100, Math.max(0, utilizationPct))}%` }}
            />
          </div>

          <fieldset
            disabled={snapshot.frozen}
            className="grid grid-cols-1 gap-4 border-t border-outline-variant pt-4 md:grid-cols-2 disabled:opacity-55"
          >
            <legend className="sr-only">Card spending channel controls</legend>
            {CHANNEL_LABELS.map(({ key, label }) => (
              <label
                key={key}
                className="flex cursor-pointer items-center justify-between gap-3 rounded-sm border border-outline-variant bg-surface-container p-3.5"
              >
                <span className="font-label text-label-lg text-on-surface">{label}</span>
                <input
                  type="checkbox"
                  className="bom-checkbox"
                  checked={snapshot.channels[key]}
                  onChange={() => toggleChannel(key)}
                />
              </label>
            ))}
          </fieldset>
        </Card>
      </section>

      <section className="flex flex-col gap-4">
        <h2 className="font-headline text-headline-md text-on-surface">
          Recent Card Authorizations
        </h2>
        <TableContainer>
          <Table>
            <TableHead>
              <tr>
                <Th>MSD / Time</Th>
                <Th>Merchant</Th>
                <Th>Channel</Th>
                <Th className="text-right">Amount</Th>
              </tr>
            </TableHead>
            <TableBody>
              {snapshot.authorizations.map((auth) => (
                <Tr key={auth.id}>
                  <Td className="font-mono text-mono-sm tabular-nums text-on-surface-variant whitespace-nowrap">
                    {auth.solTime}
                  </Td>
                  <Td className="font-body text-body-md">{auth.merchant}</Td>
                  <Td className="font-mono text-mono-sm text-on-surface-variant whitespace-nowrap">
                    {auth.channel}
                  </Td>
                  <Td className="font-mono text-mono-md tabular-nums text-right whitespace-nowrap">
                    {formatMinor(auth.amountMinor, 'UNI')}
                  </Td>
                </Tr>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      </section>

      <Modal
        open={freezeConfirmOpen}
        onClose={() => setFreezeConfirmOpen(false)}
        title={snapshot.frozen ? 'Unfreeze Titanium Reserve Card' : 'Freeze Titanium Reserve Card'}
        description={
          snapshot.frozen
            ? 'Re-enables configured spending channels immediately in this simulated preview.'
            : 'Blocks all NFC, transit, and Earth-link e-commerce authorizations immediately in this simulated preview.'
        }
      >
        <div className="flex items-center justify-end gap-3">
          <Button variant="secondary" onClick={() => setFreezeConfirmOpen(false)}>
            Cancel
          </Button>
          <Button
            variant={snapshot.frozen ? 'primary' : 'destructive'}
            onClick={handleFreezeToggle}
          >
            {snapshot.frozen ? 'Confirm Unfreeze' : 'Confirm Freeze'}
          </Button>
        </div>
      </Modal>
    </div>
  );
}
