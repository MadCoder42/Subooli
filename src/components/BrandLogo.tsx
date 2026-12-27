import { useId } from 'react';

export interface BrandLogoProps {
  compact?: boolean;
  className?: string;
}

export function BrandLogo({ compact = false, className = '' }: BrandLogoProps) {
  const gradId = useId();

  return (
    <div
      dir="ltr"
      className={`inline-flex items-center gap-2.5 select-none ${className}`}
      aria-label="Subooli"
    >
      <svg
        width={compact ? 28 : 32}
        height={compact ? 28 : 32}
        viewBox="0 0 64 64"
        fill="none"
        xmlns="http://www.w3.org/2000/svg"
        className="shrink-0 drop-shadow-[0_2px_8px_rgba(255,94,58,0.28)]"
        aria-hidden="true"
      >
        <defs>
          <linearGradient
            id={gradId}
            x1="6"
            y1="4"
            x2="58"
            y2="60"
            gradientUnits="userSpaceOnUse"
          >
            <stop offset="0%" stopColor="#FF5E3A" />
            <stop offset="100%" stopColor="#FF9F2E" />
          </linearGradient>
        </defs>
        <rect x="2" y="2" width="60" height="60" rx="16" fill={`url(#${gradId})`} />
        <rect
          x="3"
          y="3"
          width="58"
          height="58"
          rx="15"
          stroke="rgba(255,255,255,0.22)"
          strokeWidth="1.5"
        />
        <rect x="15.5" y="21" width="7.5" height="15" rx="3.75" fill="#FFFFFF" fillOpacity="0.92" />
        <rect x="28.25" y="13" width="7.5" height="23" rx="3.75" fill="#FFFFFF" />
        <rect x="41" y="17" width="7.5" height="15" rx="3.75" fill="#FFFFFF" fillOpacity="0.92" />
        <rect x="13" y="42" width="23" height="9.5" rx="4.75" fill="#FFFFFF" />
        <rect x="39" y="42" width="12" height="9.5" rx="4.75" fill="#FFFFFF" fillOpacity="0.52" />
      </svg>

      {!compact && (
        <span
          className="inline-flex items-baseline text-[1.15rem] font-extrabold tracking-[-0.03em] leading-none text-[var(--text-primary)]"
          style={{ fontFamily: "'Plus Jakarta Sans', system-ui, sans-serif" }}
        >
          <span>Subooli</span>
          <span
            className="inline-block w-1.5 h-1.5 rounded-full ms-0.5"
            style={{
              background: 'linear-gradient(135deg, #FF5E3A 0%, #FF9F2E 100%)',
            }}
            aria-hidden="true"
          />
        </span>
      )}
    </div>
  );
}

export default BrandLogo;
