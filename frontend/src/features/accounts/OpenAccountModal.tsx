import { useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { accountsApi } from '@/api/endpoints/accounts';
import { BomApiError } from '@/api/errors';
import { Button } from '@/components/ui/Button';
import { Modal } from '@/components/ui/Modal';
import { AlertBanner } from '@/components/ui/AlertBanner';
import { FieldShell, Select } from '@/components/ui/Field';
import { useToast } from '@/components/ui/Toast';

export function OpenAccountModal({ open, onClose }: { open: boolean; onClose: () => void }) {
  const [accountType, setAccountType] = useState<'CHECKING' | 'SAVINGS'>('SAVINGS');
  const queryClient = useQueryClient();
  const toast = useToast();

  const mutation = useMutation({
    mutationFn: () => accountsApi.open({ type: accountType }),
    onSuccess: (created) => {
      toast.push({
        tone: 'success',
        title: `${created.type === 'CHECKING' ? 'Checking' : 'Savings'} account opened`,
        description: `Account ${created.accountNumber} (${created.currency})`,
      });
      void queryClient.invalidateQueries({ queryKey: ['accounts'] });
      onClose();
    },
  });

  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Open Sovereign Reserve Account"
      description="Opens a new UNI liability account under Martian Sovereign Charter 04. Requires active KYC status."
    >
      <div className="flex flex-col gap-5">
        {mutation.isError ? (
          <AlertBanner
            tone="error"
            traceId={mutation.error instanceof BomApiError ? mutation.error.traceId : undefined}
          >
            {mutation.error instanceof BomApiError
              ? mutation.error.userMessage
              : 'Unable to open account.'}
          </AlertBanner>
        ) : null}

        <FieldShell
          label="Account type"
          htmlFor="open-account-type"
          hint="All newly opened reserve accounts settle in Universal Credit (UNI)."
        >
          <Select
            id="open-account-type"
            value={accountType}
            onChange={(e) => setAccountType(e.target.value as 'CHECKING' | 'SAVINGS')}
          >
            <option value="CHECKING">Checking (Primary Settlement)</option>
            <option value="SAVINGS">Savings (Reserve Vault)</option>
          </Select>
        </FieldShell>

        <div className="flex items-center justify-end gap-3">
          <Button variant="secondary" onClick={onClose}>
            Cancel
          </Button>
          <Button disabled={mutation.isPending} onClick={() => mutation.mutate()}>
            {mutation.isPending ? 'Opening…' : 'Open Account'}
          </Button>
        </div>
      </div>
    </Modal>
  );
}
