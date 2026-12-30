import type { ReactNode } from 'react'

const ICONS = {
  ok: (
    <>
      <circle cx="8" cy="8" r="8" fill="#0a8a1c" />
      <path d="M4.5 8.2l2.4 2.4 4.6-5" />
    </>
  ),
  problem: (
    <>
      <path d="M8 0l8 15H0z" fill="#c92a2b" stroke="none" />
      <path d="M8 5.2v4.6M8 12.3v.2" />
    </>
  ),
  warning: (
    <>
      <rect width="16" height="16" rx="4" fill="#9a5b00" />
      <path d="M8 4v5M8 12v.2" />
    </>
  ),
  neutral: (
    <>
      <circle cx="8" cy="8" r="8" fill="#5b616b" />
      <path d="M4.8 8h6.4" />
    </>
  ),
}

export function StatusLabel({ tone, children }: { tone: keyof typeof ICONS; children: ReactNode }) {
  return (
    <span className={`status status-${tone}`}>
      <svg
        aria-hidden="true"
        width="16"
        height="16"
        viewBox="0 0 16 16"
        fill="none"
        strokeWidth="1.8"
        strokeLinecap="round"
        strokeLinejoin="round"
      >
        {ICONS[tone]}
      </svg>
      <span>{children}</span>
    </span>
  )
}
