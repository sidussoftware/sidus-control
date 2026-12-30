import { useEffect } from 'react'

/** The title of the browser's tab. Until a page sets it, it is the one of index.html. */
export function usePageTitle(title: string) {
  useEffect(() => {
    document.title = `${title} · Sidus Control`
  }, [title])
}
