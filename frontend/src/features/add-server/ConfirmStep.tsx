import { useMutation } from '@tanstack/react-query'
import { useRef } from 'react'
import { Trans, useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router'
import { api, ApiError } from '../../api/client'
import { useRefresh } from '../../api/queries'
import type { Server } from '../../api/types'
import { Button } from '../../components/Button'
import { ErrorMessage } from '../../components/ErrorMessage'
import { GuideLink } from '../../components/GuideLink'
import { StatusLabel } from '../../components/StatusLabel'

/**
 * Checks the connection, and stores the identity of the server once the owner has compared it. Each
 * check is asked for: a server refuses for a while an address that fails often.
 */
export function ConfirmStep({ server, submitLabel }: { server: Server; submitLabel: string }) {
  // With a key: what was found at one address must not be confirmed for another, or for another server.
  const place = [server.id, server.address, server.sshPort].join(' ')
  return <Confirmation key={place} server={server} submitLabel={submitLabel} />
}

function Confirmation({ server, submitLabel }: { server: Server; submitLabel: string }) {
  const path = `/servers/${server.id}`
  const { t } = useTranslation()
  const navigate = useNavigate()
  const refresh = useRefresh()
  const checkButton = useRef<HTMLButtonElement>(null)
  const check = useMutation({
    mutationFn: () =>
      api<{ fingerprint: string; confirmed: boolean }>(`${path}/probe`, { method: 'POST' }),
  })
  const confirm = useMutation({
    mutationFn: (fingerprint: string) =>
      api(`${path}/confirm`, {
        method: 'POST',
        body: JSON.stringify({ fingerprint }),
      }),
    onSuccess: refresh,
    onError: (error) => {
      if (error instanceof ApiError && error.code === 'FINGERPRINT_MISMATCH') forgetCheck()
    },
  })
  const isBusy = check.isPending || confirm.isPending
  // Once another server has answered, the panel reads nothing until a confirmation, even of this one.
  const isSame = check.data?.confirmed && server.status !== 'HOST_KEY_CHANGED'
  const fingerprint = isSame ? undefined : check.data?.fingerprint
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
            : check.data && (
                <StatusLabel tone="ok">
                  {t(isSame ? 'confirm.same' : 'confirm.checked')}
                </StatusLabel>
              )}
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
                confirm.mutate(fingerprint, { onSuccess: () => navigate(path) })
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
