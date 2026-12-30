import { useEffect, useRef } from 'react'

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
 * Moves the focus to the first wrong field each time there are new errors.
 *
 * @param step for a form in more than one step: the errors can bring back to another one
 */
export function useFocusFirstError(errors: object, step?: number) {
  const form = useRef<HTMLFormElement>(null)
  useEffect(() => {
    form.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus()
  }, [errors, step])
  return form
}
