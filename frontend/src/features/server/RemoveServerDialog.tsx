import { useMutation } from '@tanstack/react-query'
import { useId, useRef, useState, type SubmitEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router'
import { api, type FieldErrors } from '../../api/client'
import { useRefresh } from '../../api/queries'
import type { Server } from '../../api/types'
import { Button } from '../../components/Button'
import { ErrorMessage } from '../../components/ErrorMessage'
import { Field } from '../../components/Field'
import { useFocusFirstError } from '../../components/focus'

/** The button to remove a server, and the dialog that asks for its name first. */
export function RemoveServer({ server }: { server: Server }) {
  const { t } = useTranslation()
  const id = useId()
  const navigate = useNavigate()
  const refresh = useRefresh()
  const dialog = useRef<HTMLDialogElement>(null)
  const [typed, setTyped] = useState('')
  const [errors, setErrors] = useState<FieldErrors>({})
  const form = useFocusFirstError(errors)
  const remove = useMutation({
    mutationFn: () => api(`/servers/${server.id}`, { method: 'DELETE' }),
    // Not waited for: this page would first say that the server is not there any more.
    onSuccess: () => void refresh(),
  })

  function submit(event: SubmitEvent) {
    event.preventDefault()
    if (remove.isPending) return
    const matches = typed.trim() === server.name
    setErrors(matches ? {} : { name: 'remove.mismatch' })
    if (matches) remove.mutate(undefined, { onSuccess: () => navigate('/', { replace: true }) })
  }

  function forget() {
    setTyped('')
    setErrors({})
    if (!remove.isPending) remove.reset()
  }

  return (
    <>
      <Button onClick={() => dialog.current!.showModal()}>{t('remove.open')}</Button>
      {/* The browser itself closes it with Escape, and gives the focus back to the button. */}
      <dialog
        ref={dialog}
        aria-labelledby={`${id}-title`}
        aria-describedby={`${id}-text`}
        onClose={forget}
      >
        <form ref={form} noValidate onSubmit={submit}>
          <h2 id={`${id}-title`}>{t('remove.title', { name: server.name })}</h2>
          <div id={`${id}-text`} className="section">
            <p>{t('remove.history')}</p>
            <p>{t('remove.script')}</p>
            <p>
              <code>sudo sidus-setup --remove</code>
            </p>
          </div>
          <Field
            label={t('remove.type', { name: server.name })}
            value={typed}
            error={errors.name}
            autoComplete="off"
            onChange={(event) => setTyped(event.target.value)}
          />
          {remove.error && <ErrorMessage error={remove.error} />}
          <div className="actions actions-result">
            <Button type="submit" className="button button-danger" aria-disabled={remove.isPending}>
              {t('remove.submit')}
            </Button>
            <Button onClick={() => dialog.current!.close()}>{t('remove.cancel')}</Button>
            <div role="status">{remove.isPending && t('remove.removing')}</div>
          </div>
          <div className="visually-hidden" aria-live="assertive" />
        </form>
      </dialog>
    </>
  )
}
