import { useTranslation } from 'react-i18next'
import type { FieldErrors } from '../../api/client'
import { Field } from '../../components/Field'
import type { IdentityValues } from './values'

interface Props {
  values: IdentityValues
  errors: FieldErrors
  onChange: (change: Partial<IdentityValues>) => void
}

/** What the server is called here, and where it is. */
export function ServerIdentityFields({ values, errors, onChange }: Props) {
  const { t } = useTranslation()
  const field = (name: keyof IdentityValues) => ({
    label: t(`serverForm.${name}`),
    value: values[name],
    error: errors[name],
    autoComplete: 'off',
    onChange: (event: { target: { value: string } }) => onChange({ [name]: event.target.value }),
  })
  return (
    <div className="field-row">
      <Field {...field('name')} />
      <Field {...field('address')} />
      <Field {...field('sshPort')} inputMode="numeric" />
    </div>
  )
}
