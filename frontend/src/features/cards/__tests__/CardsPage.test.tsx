import { describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ToastProvider } from '@/components/ui/Toast';
import { CardsPage } from '../CardsPage';

function renderCards() {
  return render(
    <ToastProvider>
      <CardsPage />
    </ToastProvider>,
  );
}

describe('CardsPage (Phase 2 preview)', () => {
  it('requires confirmation to freeze card and locks controls while frozen', async () => {
    const user = userEvent.setup();
    renderCards();

    expect(screen.getByText('ACTIVE')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Freeze Card' }));
    expect(screen.getByRole('dialog')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Confirm Freeze' }));
    expect(screen.getByText('FROZEN')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Reveal Credentials' })).toBeDisabled();
    expect(screen.getByRole('checkbox', { name: /Orbital Transit/i })).toBeDisabled();
  });

  it('reveals demo credentials on demand', async () => {
    const user = userEvent.setup();
    renderCards();

    expect(screen.getByText('•••• •••• •••• 4829')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Reveal Credentials' }));
    expect(screen.getByText('4999 0000 0000 4829')).toBeInTheDocument();
  });
});
