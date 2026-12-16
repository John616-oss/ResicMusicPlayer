import React from 'react';
import type { AccentColor } from '../types/music';

interface ReSicLogoProps {
  size?: number;
  accent?: AccentColor;
  showWordmark?: boolean;
}

export const ReSicLogo: React.FC<ReSicLogoProps> = ({
  size = 32,
  accent = 'violet',
  showWordmark = true,
}) => {
  const strokeColor =
    accent === 'adaptive'
      ? 'var(--resic-accent-hi, #a78bfa)'
      : accent === 'blue'
        ? '#38bdf8'
        : accent === 'silver'
          ? '#e4e4e7'
          : '#a78bfa';

  return (
    <div className="inline-flex items-center gap-2.5 select-none shrink-0">
      <svg
        width={size}
        height={size}
        viewBox="0 0 40 40"
        fill="none"
        xmlns="http://www.w3.org/2000/svg"
        aria-hidden="true"
        className="shrink-0"
      >
        <rect
          x="1"
          y="1"
          width="38"
          height="38"
          rx="11"
          fill="#0B0C10"
          stroke="rgba(255,255,255,0.14)"
          strokeWidth="1.2"
        />
        <circle
          cx="20"
          cy="20"
          r="11.5"
          stroke="rgba(255,255,255,0.22)"
          strokeWidth="1.2"
          strokeDasharray="48 16"
        />
        <path
          d="M15.5 27V13.5H21.2C23.8 13.5 25.5 15 25.5 17.4C25.5 19.6 24 21.1 21.6 21.3L25.8 27H22.7L18.9 21.6H18V27H15.5ZM18 19.5H20.8C22.2 19.5 23 18.7 23 17.5C23 16.3 22.2 15.6 20.8 15.6H18V19.5Z"
          fill="#F8FAFC"
        />
        <circle cx="28.5" cy="11.5" r="2.2" fill={strokeColor} />
      </svg>
      {showWordmark && (
        <span className="font-display text-lg font-semibold tracking-tight text-white whitespace-nowrap">
          ReSic
        </span>
      )}
    </div>
  );
};
