import { useRef, useState } from 'react'
import { Trans, useTranslation } from 'react-i18next'
import { Button } from '../../components/Button'
import { GuideLink } from '../../components/GuideLink'
import { StatusLabel } from '../../components/StatusLabel'

/** The line for the installer. The command that runs it is only in the guide, never here. */
export function ConfigLine({ line }: { line: string }) {
  const { t } = useTranslation()
  const [result, setResult] = useState<'copied' | 'selected'>()
  const element = useRef<HTMLPreElement>(null)

  async function copy() {
    setResult(undefined) // so that it is said again
    try {
      await navigator.clipboard.writeText(line)
      setResult('copied')
    } catch {
      // The clipboard is there only on https, and with the permission of the browser.
      getSelection()?.selectAllChildren(element.current!)
      setResult(document.execCommand('copy') ? 'copied' : 'selected')
    }
  }

  return (
    <>
      <p>
        <Trans i18nKey="configLine.guide" components={{ guide: <GuideLink page="add-server" /> }} />
      </p>
      <p>{t('configLine.paste')}</p>
      <pre ref={element} className="config-line">
        {line}
      </pre>
      <div className="actions actions-result">
        <Button onClick={copy}>{t('configLine.copy')}</Button>
        <div role="status">
          {result && (
            <StatusLabel tone={result === 'copied' ? 'ok' : 'neutral'}>
              {t(`configLine.${result}`)}
            </StatusLabel>
          )}
        </div>
      </div>
      <p className="muted">{t('configLine.content')}</p>
    </>
  )
}
