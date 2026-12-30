import { useEffect, useId, useRef, useState, type ComponentProps } from 'react'
import { useTranslation } from 'react-i18next'
import { Button } from './Button'

interface Props extends ComponentProps<'input'> {
  label: string
  hint?: string
  /** Translation key, as in ApiError.fieldErrors. */
  error?: string
}

/**
 * An input with its label, hint and error. What is typed here is a name, an address or a code, so
 * the browser must not correct it. A password can be shown, until the form is sent.
 */
export function Field({ label, hint, error, type = 'text', ...input }: Props) {
  const { t } = useTranslation()
  const id = useId()
  const [shown, setShown] = useState(false)
  const element = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (!shown) return
    const form = element.current?.closest('form')
    const hide = () => setShown(false)
    form?.addEventListener('submit', hide)
    return () => form?.removeEventListener('submit', hide)
  }, [shown])
  const describedBy = [error && `${id}-error`, hint && `${id}-hint`].filter(Boolean).join(' ')
  return (
    <div ref={element} className="field">
      <label htmlFor={id}>{label}</label>
      <div className="field-input">
        <input
          id={id}
          type={shown ? 'text' : type}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy || undefined}
          autoCapitalize="none"
          autoCorrect="off"
          spellCheck={false}
          {...input}
        />
        {type === 'password' && (
          <Button
            aria-label={t(shown ? 'field.hidePassword' : 'field.showPassword')}
            onClick={() => setShown(!shown)}
          >
            {t(shown ? 'field.hide' : 'field.show')}
          </Button>
        )}
      </div>
      {error && (
        <p id={`${id}-error`} className="field-error">
          {t([error, 'errors.BAD_REQUEST'])}
        </p>
      )}
      {hint && (
        <p id={`${id}-hint`} className="hint">
          {hint}
        </p>
      )}
    </div>
  )
}
