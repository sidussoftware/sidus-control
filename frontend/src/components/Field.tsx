import { useId, useState, type ComponentProps } from 'react'
import { useTranslation } from 'react-i18next'
import { Button } from './Button'

interface Props extends ComponentProps<'input'> {
  label: string
  hint?: string
  /** Translation key, as in ApiError.fieldErrors. */
  error?: string
}

/** An input with its label, hint and error. A password can be shown. */
export function Field({ label, hint, error, type = 'text', ...input }: Props) {
  const { t } = useTranslation()
  const id = useId()
  const [shown, setShown] = useState(false)
  const describedBy = [error && `${id}-error`, hint && `${id}-hint`].filter(Boolean).join(' ')
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      <div className="field-input">
        <input
          id={id}
          type={shown ? 'text' : type}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy || undefined}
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
