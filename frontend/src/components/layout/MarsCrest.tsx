export function MarsCrest({ className = 'h-8 w-8' }: { className?: string }) {
  return (
    <svg
      viewBox="0 0 32 32"
      fill="none"
      aria-hidden="true"
      className={className}
    >
      <circle cx="16" cy="16" r="15" fill="#E07148" stroke="#56423C" strokeWidth="1" />
      <path
        d="M4.5 21.5C9.5 18.2 21.5 17.5 27.8 20.4"
        stroke="#471100"
        strokeWidth="1.25"
        strokeOpacity="0.45"
      />
      <path
        d="M6.5 11.2C11.8 9.2 19.6 9.6 25.2 12.2"
        stroke="#FFB59C"
        strokeWidth="1.1"
        strokeOpacity="0.55"
      />
      <circle cx="21.5" cy="14" r="2.1" fill="#471100" fillOpacity="0.22" />
    </svg>
  );
}
