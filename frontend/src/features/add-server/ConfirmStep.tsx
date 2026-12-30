import { useMutation } from '@tanstack/react-query'
import { useRef } from 'react'
import { Trans, useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router'
import { api, ApiError } from '../../api/client'
import { useRefresh } from '../../api/queries'
import { Button } from '../../components/Button'
import { ErrorMessage } from '../../components/ErrorMessage'
import { GuideLink } from '../../components/GuideLink'
import { StatusLabel } from '../../components/StatusLabel'

/**
 * Checks the connection, and stores the identity of the server once the owner has compared it. Each
 * check is asked for: a server refuses for a while an address that fails often.
 */
export function ConfirmStep({ serverId, submitLabel }: { serverId: string; submitLabel: string }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const refresh = useRefresh()
  const checkButton = useRef<HTMLButtonElement>(null)
  const check = useMutation({
    mutationFn: () =>
      api<{ fingerprint: string }>(`/servers/${serverId}/probe`, { method: 'POST' }),
  })
  const confirm = useMutation({
    mutationFn: (fingerprint: string) =>
      api(`/servers/${serverId}/confirm`, {
        method: 'POST',
        body: JSON.stringify({ fingerprint }),
      }),
    onSuccess: refresh,
    onError: (error) => {
      if (error instanceof ApiError && error.code === 'FINGERPRINT_MISMATCH') forgetCheck()
    },
  })
  const isBusy = check.isPending || confirm.isPending
  const fingerprint = check.data?.fingerprint
  const error = check.error ?? confirm.error

  /** The buttons below go away, so the focus returns to the one that starts again. */
  function forgetCheck() {
    check.reset()
    checkButton.current?.focus()
  }

  return (
    <>
      <p className="muted">{t('confirm.when')}</p>
      <div className="actions actions-result">
        {/* Not `disabled`, which would take the focus away from whoever uses the keyboard. */}
        <Button
          ref={checkButton}
          aria-disabled={isBusy}
          onClick={() => {
            if (isBusy) return
            confirm.reset()
            check.mutate()
          }}
        >
          {t('confirm.check')}
        </Button>
        <div role="status">
          {isBusy
            ? t(check.isPending ? 'confirm.checking' : 'confirm.confirming')
            : fingerprint && <StatusLabel tone="ok">{t('confirm.checked')}</StatusLabel>}
        </div>
      </div>
      {error && <ErrorMessage error={error} />}
      {fingerprint && (
        <>
          <p>{t('confirm.compare')}</p>
          <p className="fingerprint">{fingerprint}</p>
          <p className="muted">
            <Trans i18nKey="confirm.lost" components={{ guide: <GuideLink page="add-server" /> }} />
          </p>
          <div className="actions">
            <Button
              primary
              aria-disabled={isBusy}
              onClick={() => {
                if (isBusy) return
                confirm.mutate(fingerprint, { onSuccess: () => navigate(`/servers/${serverId}`) })
              }}
            >
              {submitLabel}
            </Button>
            <Button
              aria-disabled={isBusy}
              onClick={() => {
                if (isBusy) return
                confirm.reset()
                forgetCheck()
              }}
            >
              {t('confirm.cancel')}
            </Button>
          </div>
        </>
      )}
    </>
  )
}
