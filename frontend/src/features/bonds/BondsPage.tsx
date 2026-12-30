import { useState } from 'react';
import { Card } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { AlertBanner } from '@/components/ui/AlertBanner';
import { Modal } from '@/components/ui/Modal';
import { FieldShell, Input } from '@/components/ui/Field';
import { Table, TableBody, TableContainer, TableHead, Td, Th, Tr } from '@/components/ui/Table';
import { useToast } from '@/components/ui/Toast';
import { formatMinor, formatMinorInput, parseToMinor } from '@/lib/money';
import {
  bondsService,
  computeWeightedApyBps,
  formatBasisPoints,
  type BondTranche,
} from './bondsService';

export function BondsPage() {
  const toast = useToast();
  const [snapshot, setSnapshot] = useState(() => bondsService.load());
  const [activeTranche, setActiveTranche] = useState<BondTranche | null>(null);
  const [amountInput, setAmountInput] = useState('');
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const totalPrincipal = snapshot.holdings.reduce((acc, h) => acc + h.principalMinor, 0n);
  const weightedApyBps = computeWeightedApyBps(snapshot.holdings);

  function openSubscribe(tranche: BondTranche) {
    setActiveTranche(tranche);
    setAmountInput(formatMinorInput(tranche.minPrincipalMinor));
    setErrorMsg(null);
  }

  function handleSubscribe() {
    if (!activeTranche) return;
    const minor = parseToMinor(amountInput);
    if (!minor || minor < activeTranche.minPrincipalMinor) {
      setErrorMsg(
        `Minimum subscription is ${formatMinor(activeTranche.minPrincipalMinor, 'UNI')}.`,
      );
      return;
    }
    const next = bondsService.subscribe(snapshot, activeTranche, minor);
    setSnapshot(next);
    setActiveTranche(null);
    toast.push({
      tone: 'success',
      title: 'Simulated subscription recorded',
      description: `${formatMinor(minor, 'UNI')} added to ${activeTranche.issuer}.`,
    });
  }

  return (
    <div className="flex flex-col gap-8">
      <AlertBanner
        tone="info"
        title="Simulated Preview · Backend Endpoints Planned (Phase 2)"
        action={
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              setSnapshot(bondsService.reset());
              toast.push({ tone: 'info', title: 'Bond preview reset to baseline fixtures' });
            }}
          >
            Reset Preview
          </Button>
        }
      >
        Colony Bonds run against a local typed mock adapter and do not debit your live Mars Core ledger.
      </AlertBanner>

      {/* Fixed Income Summary */}
      <Card className="grid grid-cols-1 gap-6 md:grid-cols-3">
        <div className="flex flex-col gap-1">
          <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
            Subscribed Principal
          </span>
          <span className="font-mono text-mono-lg tabular-nums text-on-surface whitespace-nowrap">
            {formatMinor(totalPrincipal, 'UNI')}
          </span>
        </div>
        <div className="flex flex-col gap-1">
          <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
            Weighted Portfolio Yield
          </span>
          <span className="font-mono text-mono-lg tabular-nums text-success-text whitespace-nowrap">
            +{formatBasisPoints(weightedApyBps)} APY
          </span>
        </div>
        <div className="flex flex-col gap-1">
          <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
            Next Coupon Disbursement
          </span>
          <span className="font-mono text-mono-lg tabular-nums text-primary whitespace-nowrap">
            {snapshot.nextCouponSol}
          </span>
        </div>
      </Card>

      {/* Open Sovereign Tranches */}
      <section className="flex flex-col gap-4">
        <h1 className="font-headline text-headline-md text-on-surface">Open Sovereign Tranches</h1>
        <div className="grid grid-cols-1 items-stretch gap-6 md:grid-cols-2">
          {snapshot.openTranches.map((tranche) => (
            <Card key={tranche.id} tone="default" className="flex h-full flex-col justify-between gap-6">
              <div className="flex items-start justify-between gap-4">
                <div>
                  <h2 className="font-title text-title-md text-on-surface">{tranche.issuer}</h2>
                  <p className="font-body text-body-md text-on-surface-variant">{tranche.series}</p>
                </div>
                <span className="font-mono text-mono-md tabular-nums text-success-text whitespace-nowrap">
                  +{formatBasisPoints(tranche.apyBasisPoints)} APY
                </span>
              </div>

              <div className="flex flex-col gap-2">
                <p className="font-body text-body-md text-on-surface-variant">
                  {tranche.description}
                </p>
                <span className="font-mono text-mono-sm text-on-surface-variant">
                  MATURITY: {tranche.maturitySol} · MIN {formatMinor(tranche.minPrincipalMinor, 'UNI')}
                </span>
              </div>

              <div className="flex items-center justify-end border-t border-outline-variant pt-4">
                <Button size="sm" onClick={() => openSubscribe(tranche)}>
                  Subscribe Tranche
                </Button>
              </div>
            </Card>
          ))}
        </div>
      </section>

      {/* Active Holdings Table */}
      <section className="flex flex-col gap-4">
        <h2 className="font-headline text-headline-md text-on-surface">Active Bond Holdings</h2>
        <TableContainer>
          <Table>
            <TableHead>
              <tr>
                <Th>Issuance</Th>
                <Th>Coupon</Th>
                <Th>Maturity</Th>
                <Th className="text-right">Principal</Th>
              </tr>
            </TableHead>
            <TableBody>
              {snapshot.holdings.map((holding) => (
                <Tr key={holding.id}>
                  <Td className="font-body text-body-md">{holding.issuance}</Td>
                  <Td className="font-mono text-mono-sm tabular-nums text-success-text whitespace-nowrap">
                    {formatBasisPoints(holding.couponBasisPoints)}
                  </Td>
                  <Td className="font-mono text-mono-sm tabular-nums text-on-surface-variant whitespace-nowrap">
                    {holding.maturitySol}
                  </Td>
                  <Td className="font-mono text-mono-md tabular-nums text-right whitespace-nowrap">
                    {formatMinor(holding.principalMinor, 'UNI')}
                  </Td>
                </Tr>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      </section>

      <Modal
        open={Boolean(activeTranche)}
        onClose={() => setActiveTranche(null)}
        title={activeTranche ? `Subscribe — ${activeTranche.issuer}` : 'Subscribe Tranche'}
        description="Simulated local subscription; updates portfolio preview metrics without touching live balances."
      >
        <div className="flex flex-col gap-4">
          {errorMsg ? <AlertBanner tone="error">{errorMsg}</AlertBanner> : null}
          <FieldShell
            label="Subscription principal (UNI)"
            htmlFor="bond-amount"
            hint={
              activeTranche
                ? `Minimum ${formatMinor(activeTranche.minPrincipalMinor, 'UNI')} · +${formatBasisPoints(activeTranche.apyBasisPoints)} APY`
                : undefined
            }
          >
            <Input
              id="bond-amount"
              mono
              inputMode="decimal"
              value={amountInput}
              onChange={(e) => setAmountInput(e.target.value)}
            />
          </FieldShell>
          <div className="flex items-center justify-end gap-3 pt-2">
            <Button variant="secondary" onClick={() => setActiveTranche(null)}>
              Cancel
            </Button>
            <Button onClick={handleSubscribe}>Confirm Subscription</Button>
          </div>
        </div>
      </Modal>
    </div>
  );
}
