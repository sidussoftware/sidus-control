import { Fragment, useId } from 'react'
import { useTranslation } from 'react-i18next'
import type { FieldErrors } from '../../api/client'
import { Field } from '../../components/Field'
import { roleOf, type SettingsValues } from './values'

interface Props {
  values: SettingsValues
  errors: FieldErrors
  onChange: (change: Partial<SettingsValues>) => void
}

/** What goes into the configuration line. */
export function ServerSettingsFields({ values, errors, onChange }: Props) {
  const { t } = useTranslation()
  const roleHint = useId()
  const { docker } = values
  const role = roleOf(values)
  return (
    <>
      <fieldset>
        <legend>{t('serverForm.docker')}</legend>
        {(['ROOT', 'ROOTLESS', 'NONE'] as const).map((value) => (
          <label key={value} className="choice">
            <input
              type="radio"
              name="docker"
              checked={docker === value}
              onChange={() => onChange({ docker: value })}
            />
            <span>{t(`serverForm.dockerMode.${value}`)}</span>
          </label>
        ))}
      </fieldset>
      {docker === 'ROOTLESS' && (
        <Field
          label={t('serverForm.dockerUser')}
          hint={t('serverForm.dockerUserHint')}
          value={values.dockerUser}
          error={errors.dockerUser}
          autoComplete="off"
          onChange={(event) => onChange({ dockerUser: event.target.value })}
        />
      )}
      <fieldset>
        <legend>{t('serverForm.role')}</legend>
        {(['APPS', 'READ_ONLY'] as const).map((value) => (
          <Fragment key={value}>
            <label className="choice">
              <input
                type="radio"
                name="role"
                checked={role === value}
                disabled={docker === 'NONE' && value === 'APPS'}
                aria-describedby={value === 'APPS' ? roleHint : undefined}
                onChange={() => onChange({ role: value })}
              />
              <span>{t(`serverForm.roles.${value}`)}</span>
            </label>
            {value === 'APPS' && (
              <p id={roleHint} className="hint choice-hint">
                {t('serverForm.appsLater')}
              </p>
            )}
          </Fragment>
        ))}
        {docker === 'NONE' && <p className="hint">{t('serverForm.noDocker')}</p>}
      </fieldset>
      {role === 'APPS' && (
        <Field
          label={t('serverForm.appsDir')}
          hint={t('serverForm.appsDirHint')}
          value={values.appsDir}
          error={errors.appsDir}
          autoComplete="off"
          onChange={(event) => onChange({ appsDir: event.target.value })}
        />
      )}
    </>
  )
}
