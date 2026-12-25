/**
 * Authored geometric SVG marks shared across Bank of Mars.
 * Consistent stroke weights, always paired with text labels.
 */

export type SurveyMarkKind =
  | 'queued'
  | 'dispatched'
  | 'credited'
  | 'settled'
  | 'moratorium'
  | 'error'
  | 'link-up';

export function BrandMark() {
  return (
    <svg
      className="survey-mark"
      width="24"
      height="16"
      viewBox="0 0 24 16"
      fill="none"
      aria-hidden="true"
    >
      <circle cx="6.5" cy="8" r="5" stroke="#F4F5F7" strokeWidth="1.6" />
      <circle cx="18" cy="8" r="4" fill="#D47152" />
    </svg>
  );
}

export function SurveyMark({
  kind,
  size = 12,
  color,
}: {
  kind: SurveyMarkKind;
  size?: number;
  color?: string;
}) {
  switch (kind) {
    case 'queued':
      return (
        <svg
          className="survey-mark"
          width={size}
          height={size}
          viewBox="0 0 12 12"
          fill="none"
          aria-hidden="true"
        >
          <rect
            x="1.5"
            y="1.5"
            width="9"
            height="9"
            fill="#111418"
            stroke={color ?? '#C4CCD6'}
            strokeWidth="1.6"
          />
        </svg>
      );
    case 'dispatched':
      return (
        <svg
          className="survey-mark"
          width={size}
          height={size}
          viewBox="0 0 12 12"
          fill="none"
          aria-hidden="true"
        >
          <circle
            cx="6"
            cy="6"
            r="4.5"
            fill="#111418"
            stroke={color ?? '#F4F5F7'}
            strokeWidth="1.6"
          />
        </svg>
      );
    case 'credited':
      return (
        <svg
          className="survey-mark"
          width={size}
          height={size}
          viewBox="0 0 12 12"
          fill="none"
          aria-hidden="true"
        >
          <polygon points="6,0.75 11.25,6 6,11.25 0.75,6" fill={color ?? '#D47152'} />
        </svg>
      );
    case 'settled':
      return (
        <svg
          className="survey-mark"
          width={size}
          height={size}
          viewBox="0 0 12 12"
          fill="none"
          aria-hidden="true"
        >
          <circle cx="6" cy="6" r="4.8" fill={color ?? '#F4F5F7'} />
        </svg>
      );
    case 'link-up':
      return (
        <svg
          className="survey-mark"
          width={size}
          height={size}
          viewBox="0 0 12 12"
          fill="none"
          aria-hidden="true"
        >
          <circle cx="6" cy="6" r="4.2" fill={color ?? '#5DA3CF'} />
        </svg>
      );
    case 'moratorium':
      return (
        <svg
          className="survey-mark"
          width={size}
          height={size}
          viewBox="0 0 12 12"
          fill="none"
          aria-hidden="true"
        >
          <polygon points="6,1 11.2,10.5 0.8,10.5" fill={color ?? '#D9A441'} />
        </svg>
      );
    case 'error':
      return (
        <svg
          className="survey-mark"
          width={size}
          height={size}
          viewBox="0 0 12 12"
          fill="none"
          aria-hidden="true"
        >
          <path
            d="M2.2 2.2L9.8 9.8M9.8 2.2L2.2 9.8"
            stroke={color ?? '#E56B70'}
            strokeWidth="1.9"
            strokeLinecap="square"
          />
        </svg>
      );
  }
}

export function CloseIcon() {
  return (
    <svg width="16" height="16" viewBox="0 0 16 16" fill="none" aria-hidden="true">
      <path d="M3.5 3.5L12.5 12.5M12.5 3.5L3.5 12.5" stroke="currentColor" strokeWidth="1.6" />
    </svg>
  );
}
