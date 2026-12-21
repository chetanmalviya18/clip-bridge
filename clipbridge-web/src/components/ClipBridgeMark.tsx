interface ClipBridgeMarkProps {
  theme?: 'light' | 'dark';
  subtitle?: string;
}

export function ClipBridgeMark({ theme = 'light', subtitle }: ClipBridgeMarkProps) {
  const titleColor = theme === 'dark' ? '#F2F1EC' : 'var(--cb-text)';
  const subtitleColor = theme === 'dark' ? 'rgba(242, 241, 236, 0.56)' : 'var(--cb-text-faint)';
  const boxFill = theme === 'dark' ? '#242730' : '#18191D';
  const boxStroke = theme === 'dark' ? '#363A47' : '#18191D';

  return (
    <span className="inline-flex items-center gap-2.5 select-none">
      <svg
        width="28"
        height="28"
        viewBox="0 0 28 28"
        fill="none"
        xmlns="http://www.w3.org/2000/svg"
        aria-hidden="true"
        className="shrink-0"
      >
        <rect
          x="0.5"
          y="0.5"
          width="27"
          height="27"
          rx="6.5"
          fill={boxFill}
          stroke={boxStroke}
        />
        <rect x="7" y="7" width="8" height="10" rx="1.5" stroke="#93C5FD" strokeWidth="1.6" />
        <rect x="13" y="11" width="8" height="10" rx="1.5" fill="#3B82F6" fillOpacity="0.22" stroke="#F2F1EC" strokeWidth="1.6" />
      </svg>
      <span className="leading-none">
        <span
          className="block text-[14px] font-semibold tracking-[-0.02em]"
          style={{ color: titleColor }}
        >
          ClipBridge
        </span>
        {subtitle && (
          <span
            className="mt-1 block font-mono text-[10px] font-medium tracking-[0.12em] uppercase"
            style={{ color: subtitleColor }}
          >
            {subtitle}
          </span>
        )}
      </span>
    </span>
  );
}
