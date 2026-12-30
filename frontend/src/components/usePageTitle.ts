import { useEffect } from 'react'

/**
 * The title of the browser's tab. Until a page sets it, it is the one of index.html.
 *
 * @param title undefined to leave it to a component inside
 */
export function usePageTitle(title: string | undefined) {
  useEffect(() => {
    if (title) document.title = `${title} · Sidus Control`
  }, [title])
}
