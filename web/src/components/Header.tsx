import type { AppRoute } from '../domain';
import { BrandMark } from './Marks';

const NAV_ITEMS: readonly { readonly id: Exclude<AppRoute, 'track'>; readonly label: string }[] = [
  { id: 'journey', label: 'Journey' },
  { id: 'send', label: 'Send' },
  { id: 'status', label: 'Status' },
  { id: 'architecture', label: 'Architecture' },
];

export function Header({
  activeRoute,
  onNavigate,
}: {
  activeRoute: AppRoute;
  onNavigate: (route: AppRoute) => void;
}) {
  return (
    <header className="site-header">
      <button
        type="button"
        className="brand-btn"
        onClick={() => onNavigate('journey')}
        aria-label="Bank of Mars home"
      >
        <BrandMark />
        <span>Bank of Mars</span>
      </button>

      <nav className="site-nav" aria-label="Primary">
        {NAV_ITEMS.map((item) => (
          <button
            key={item.id}
            type="button"
            className="nav-link"
            aria-current={activeRoute === item.id ? 'page' : undefined}
            onClick={() => onNavigate(item.id)}
          >
            {item.label}
          </button>
        ))}
      </nav>
    </header>
  );
}
