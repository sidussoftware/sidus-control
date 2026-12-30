import type { ReactNode } from 'react'
import { guideUrl } from './guide'

interface Props {
  page: Parameters<typeof guideUrl>[0]
  /** From the translation, when it is used inside <Trans>. */
  children?: ReactNode
}

/** A page of the guide on GitHub, for the version in use. In a new tab: it is followed step by step. */
export function GuideLink({ page, children }: Props) {
  return (
    <a href={guideUrl(page, __VERSION__)} target="_blank" rel="noreferrer">
      {children}
    </a>
  )
}
