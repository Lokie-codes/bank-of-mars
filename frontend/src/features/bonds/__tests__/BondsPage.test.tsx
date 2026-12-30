import { describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ToastProvider } from '@/components/ui/Toast';
import { BondsPage } from '../BondsPage';

describe('BondsPage (Phase 2 preview)', () => {
  it('updates subscribed principal after confirming a tranche subscription', async () => {
    const user = userEvent.setup();
    render(
      <ToastProvider>
        <BondsPage />
      </ToastProvider>,
    );

    expect(screen.getByText('64,500.00 UNI')).toBeInTheDocument();
    const subscribeButtons = screen.getAllByRole('button', { name: 'Subscribe Tranche' });
    await user.click(subscribeButtons[0]!);

    const input = screen.getByLabelText(/Subscription principal/i);
    await user.clear(input);
    await user.type(input, '5500.00');
    await user.click(screen.getByRole('button', { name: 'Confirm Subscription' }));

    expect(screen.getByText('70,000.00 UNI')).toBeInTheDocument();
  });
});
