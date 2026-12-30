import { useEffect, useRef } from 'react'

/** An element that is always in the page, empty: what is added to it is read aloud. */
export const ANNOUNCEMENT_ID = 'announcement'

/**
 * Moves the focus to the element of the returned ref when `value` changes, so that whoever uses a
 * keyboard or a screen reader starts from the new content.
 *
 * @param alsoAtFirst whether to do it also when the element appears
 */
export function useFocusOnChange<T extends HTMLElement>(
  value: string | number,
  alsoAtFirst = false,
) {
  const element = useRef<T>(null)
  const previous = useRef(alsoAtFirst ? null : value)
  useEffect(() => {
    if (previous.current !== value) {
      previous.current = value
      element.current?.focus()
    }
  }, [value])
  return element
}

/**
 * Moves the focus to the first wrong field each time there are new errors: a screen reader then
 * reads its error. If the focus is there already, nothing moves, and Layout's announcement says it.
 *
 * @param step for a form in more than one step: the errors can bring back to another one
 */
export function useFocusFirstError(errors: object, step?: number) {
  const form = useRef<HTMLFormElement>(null)
  useEffect(() => {
    const field = form.current?.querySelector('input[aria-invalid="true"]') as
      HTMLInputElement | null | undefined
    if (!field) return
    if (field !== document.activeElement) return field.focus()
    // An open dialog hides the rest of the page from screen readers, so it has an element of its own.
    const announcement =
      field.closest('dialog')?.querySelector('[aria-live]') ??
      document.getElementById(ANNOUNCEMENT_ID)
    // A new element, so that the same text is said again.
    const text = document.createElement('p')
    text.textContent = document.getElementById(`${field.id}-error`)!.textContent
    announcement?.replaceChildren(text)
    return () => announcement?.replaceChildren()
  }, [errors, step])
  return form
}
